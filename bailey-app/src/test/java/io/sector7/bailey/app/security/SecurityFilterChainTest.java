package io.sector7.bailey.app.security;

import io.sector7.bailey.adapters.events.webhook.WebhookSubscription;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.pipeline.CloseConversation;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;
import io.sector7.bailey.core.port.ChannelPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova a cadeia real do Spring Security (SecurityConfiguration +
 * ApiKeyAuthenticationFilter) em volta de POST /v1/messages, sem precisar
 * de um Postgres real: ApiKeyRepository e dublado aqui, ChannelPort e
 * HandleInboundMessage tambem (o comportamento deles ja e coberto por
 * MessagesControllerTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Import(TestAiStubsConfiguration.class)
class SecurityFilterChainTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApiKeyRepository apiKeyRepository;

    @MockitoBean
    private ChannelPort httpChannelPort;

    @MockitoBean
    private HandleInboundMessage handleInboundMessage;

    @MockitoBean
    private WebhookSubscriptionRepository webhookSubscriptionRepository;

    @MockitoBean
    private ReleaseHandoff releaseHandoff;

    @MockitoBean
    private CloseConversation closeConversation;

    @Test
    void allowsActuatorHealthWithoutAnApiKey() throws Exception {
        // bug real, achado validando docker-compose de ponta a ponta: sem isso, uma
        // sonda de health-check de orquestrador (Docker, Kubernetes) sempre ve 401 e
        // pode ficar reiniciando a aplicacao em loop achando que ela esta de pe.
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsTheRequestWithoutAnAuthorizationHeader() throws Exception {
        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAKeyThatDoesNotAllowTheConfiguredBot() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-de-outro-bot", List.of("messages:write"), List.of("outro-bot"))));

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer chave-de-outro-bot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAKeyWithoutTheMessagesWriteScope() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-sem-escopo", List.of("conversations:read"), List.of("exemplo"))));

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer chave-sem-escopo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void acceptsAValidKeyWithTheRightScopeAndBot() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("messages:write"), List.of("exemplo"))));

        InboundMessage message = new InboundMessage("msg-1", new BotId("exemplo"),
                new SourceRef("http", null, null), new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), java.util.Map.of("reply_mode", "sync"));
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(any(), anyString(), any())).thenReturn(Optional.of(
                new OutboundReply(ConversationId.newId(), List.of(new ReplyPart.Text("ok")), null, List.of())));

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer chave-valida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsWebhookSubscriptionWithoutAnAuthorizationHeader() throws Exception {
        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsWebhookSubscriptionWithoutTheEventsManageScope() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-sem-escopo", List.of("messages:write"), List.of("exemplo"))));

        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .header("Authorization", "Bearer chave-sem-escopo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url": "https://x.com", "secret": "s", "event_types": ["kb.miss"]}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void acceptsAValidKeyWithTheEventsManageScope() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("events:manage"), List.of("exemplo"))));
        when(webhookSubscriptionRepository.create(any(), anyString(), anyString(), any())).thenReturn(
                new WebhookSubscription("sub-1", new BotId("exemplo"), "https://x.com", List.of("kb.miss")));

        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .header("Authorization", "Bearer chave-valida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url": "https://x.com", "secret": "s", "event_types": ["kb.miss"]}
                                """))
                .andExpect(status().isCreated());
    }

    @Test
    void rejectsWebhookSubscriptionDeleteWithoutAnAuthorizationHeader() throws Exception {
        mockMvc.perform(delete("/v1/webhooks/subscriptions/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsWebhookSubscriptionDeleteWithoutTheEventsManageScope() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-sem-escopo", List.of("messages:write"), List.of("exemplo"))));

        mockMvc.perform(delete("/v1/webhooks/subscriptions/" + UUID.randomUUID())
                        .header("Authorization", "Bearer chave-sem-escopo"))
                .andExpect(status().isForbidden());
    }

    @Test
    void acceptsAValidKeyWithTheEventsManageScopeForDelete() throws Exception {
        UUID subscriptionId = UUID.randomUUID();
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("events:manage"), List.of("exemplo"))));
        when(webhookSubscriptionRepository.delete(eq(new BotId("exemplo")), eq(subscriptionId))).thenReturn(true);

        mockMvc.perform(delete("/v1/webhooks/subscriptions/" + subscriptionId)
                        .header("Authorization", "Bearer chave-valida"))
                .andExpect(status().isNoContent());
    }

    @Test
    void rejectsHandoffReleaseWithoutAnAuthorizationHeader() throws Exception {
        mockMvc.perform(post("/v1/conversations/" + ConversationId.newId().value() + "/handoff/release"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsHandoffReleaseWithoutTheHandoffWriteScope() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-sem-escopo", List.of("messages:write"), List.of("exemplo"))));

        mockMvc.perform(post("/v1/conversations/" + ConversationId.newId().value() + "/handoff/release")
                        .header("Authorization", "Bearer chave-sem-escopo"))
                .andExpect(status().isForbidden());
    }

    @Test
    void acceptsAValidKeyWithTheHandoffWriteScopeForRelease() throws Exception {
        ConversationId conversationId = ConversationId.newId();
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("handoff:write"), List.of("exemplo"))));
        when(releaseHandoff.release(eq(conversationId), anyString())).thenReturn(Optional.of(new Conversation(
                conversationId, new BotId("exemplo"), new ContactId("5561999990000"), ConversationState.BOT_ACTIVE, 1L, null, null)));

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/handoff/release")
                        .header("Authorization", "Bearer chave-valida"))
                .andExpect(status().isOk());
    }

    @Test
    void acceptsAValidKeyWithTheHandoffWriteScopeForClose() throws Exception {
        ConversationId conversationId = ConversationId.newId();
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("handoff:write"), List.of("exemplo"))));
        when(closeConversation.close(eq(conversationId), anyString())).thenReturn(Optional.of(new Conversation(
                conversationId, new BotId("exemplo"), new ContactId("5561999990000"), ConversationState.CLOSED, 1L, null, null)));

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/close")
                        .header("Authorization", "Bearer chave-valida"))
                .andExpect(status().isOk());
    }
}
