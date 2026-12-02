package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.OptimisticLockException;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
import io.sector7.bailey.core.port.ValidationException;
import io.sector7.bailey.app.observability.ObservabilityFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MessagesController.class)
class MessagesControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChannelPort httpChannelPort;

    @MockitoBean
    private HandleInboundMessage handleInboundMessage;

    @MockitoBean
    private BotConfig botConfig;

    @MockitoBean
    private CallbackNotifier callbackNotifier;

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, null);

    private InboundMessage messageWithReplyMode(String replyMode) {
        return new InboundMessage("msg-1", botId, source, new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of("reply_mode", replyMode));
    }

    private InboundMessage messageWithReplyModeAndCallbackUrl(String replyMode, String callbackUrl) {
        return new InboundMessage("msg-1", botId, source, new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"),
                Map.of("reply_mode", replyMode, "callback_url", callbackUrl));
    }

    @Test
    void syncReplyReturnsTheMappedOutboundReply() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        OutboundReply reply = new OutboundReply(ConversationId.newId(),
                List.of(new ReplyPart.Text("Atendemos sim!")), null, List.of());
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig))).thenReturn(Optional.of(reply));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").value(reply.conversationId().value().toString()))
                .andExpect(jsonPath("$.messages[0].type").value("text"))
                .andExpect(jsonPath("$.messages[0].text").value("Atendemos sim!"))
                .andExpect(jsonPath("$.handoff").doesNotExist());
    }

    @Test
    void silentlyBlockedMessageReturnsOkWithEmptyMessages() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig))).thenReturn(Optional.empty());

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages").isEmpty());
    }

    @Test
    void replyWithHandoffIncludesItInTheResponse() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        HandoffDecision handoff = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");
        OutboundReply reply = new OutboundReply(ConversationId.newId(), List.of(), handoff, List.of());
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig))).thenReturn(Optional.of(reply));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handoff.reason").value("USER_REQUEST"))
                .andExpect(jsonPath("$.handoff.department").value("vendas"));
    }

    @Test
    void nonSyncReplyModeReturnsNotImplemented() throws Exception {
        // "channel" (push direto por um ChannelPort fora de uma chamada do modo
        // cerebro) continua sem suporte; "callback" ganhou implementacao real em
        // feature/channel-brain-callback-mode - ver os testes dedicados abaixo.
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(messageWithReplyMode("channel")));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotImplemented());
    }

    @Test
    void callbackReplyModeAcceptsImmediatelyAndDelegatesToCallbackNotifier() throws Exception {
        InboundMessage message = messageWithReplyModeAndCallbackUrl("callback", "https://n8n.cliente.com/webhook/bailey-callback");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"));

        verify(callbackNotifier).deliverAsync(
                eq("https://n8n.cliente.com/webhook/bailey-callback"), eq(message), anyString(), eq(botConfig), eq(handleInboundMessage));
    }

    @Test
    void callbackReplyModeWithoutCallbackUrlReturnsBadRequestProblemDetail() throws Exception {
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(messageWithReplyMode("callback")));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("reply_mode 'callback' exige o campo callback_url"));
    }

    @Test
    void callbackReplyModeReturnsNotImplementedWhenNoCallbackNotifierIsConfigured() {
        // instancia a parte, sem o contexto Spring da classe (CallbackNotifier
        // sempre teria um @MockitoBean nao-nulo via mockMvc) - exercita o caminho
        // real de producao sem bailey.channel.callback.secret configurado.
        ChannelPort channelPort = mock(ChannelPort.class);
        HandleInboundMessage handler = mock(HandleInboundMessage.class);
        BotConfig config = mock(BotConfig.class);
        when(channelPort.parseWebhook(any())).thenReturn(
                List.of(messageWithReplyModeAndCallbackUrl("callback", "https://n8n.cliente.com/webhook/bailey-callback")));

        MessagesController controller = new MessagesController(channelPort, handler, config, null);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setContent("{}".getBytes(StandardCharsets.UTF_8));

        ResponseEntity<Map<String, Object>> response = controller.receive(request);

        assertThat(response.getStatusCode().value()).isEqualTo(501);
    }

    @Test
    void invalidPayloadReturnsBadRequestProblemDetail() throws Exception {
        when(httpChannelPort.parseWebhook(any())).thenThrow(new ValidationException("Campo obrigatorio ausente: bot_id"));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Campo obrigatorio ausente: bot_id"));
    }

    @Test
    void usesTheTraceIdPutByObservabilityFilterWhenPresent() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(eq(message), eq("trace-do-filtro"), eq(botConfig))).thenReturn(Optional.empty());

        mockMvc.perform(post("/v1/messages")
                        .requestAttr(ObservabilityFilter.TRACE_ID_ATTRIBUTE, "trace-do-filtro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentConversationUpdateReturnsConflictProblemDetail() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig)))
                .thenThrow(new OptimisticLockException("Versao desatualizada"));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void transientProviderFailureReturnsServiceUnavailableProblemDetail() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig)))
                .thenThrow(new TransientException("timeout no provedor de IA"));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void permanentProviderFailureReturnsBadGatewayProblemDetail() throws Exception {
        InboundMessage message = messageWithReplyMode("sync");
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig)))
                .thenThrow(new PermanentException("credencial do provedor invalida"));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void unsupportedMethodReturnsProblemDetailToo() throws Exception {
        mockMvc.perform(get("/v1/messages"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
