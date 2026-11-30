package io.sector7.bailey.app.security;

import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o RateLimitFilter ligado na cadeia real do Spring Security, numa
 * instancia isolada do contexto (capacity=1 via @TestPropertySource) para
 * nao interferir no bucket compartilhado de SecurityFilterChainTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "bailey.rate-limit.capacity=1",
        "bailey.rate-limit.refill-period=PT10M"
})
class RateLimitFilterChainTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApiKeyRepository apiKeyRepository;

    @MockitoBean
    private ChannelPort httpChannelPort;

    @MockitoBean
    private HandleInboundMessage handleInboundMessage;

    @Test
    void blocksTheSecondRequestFromTheSameKeyOnceTheBucketIsEmpty() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("messages:write"), List.of("exemplo"))));

        InboundMessage message = new InboundMessage("msg-1", new BotId("exemplo"),
                new SourceRef("http", null, null), new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of("reply_mode", "sync"));
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        when(handleInboundMessage.handle(any(), anyString(), any())).thenReturn(Optional.of(
                new OutboundReply(ConversationId.newId(), List.of(new ReplyPart.Text("ok")), null, List.of())));

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer chave-valida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer chave-valida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().is(429));
    }
}
