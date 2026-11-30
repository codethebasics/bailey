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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, null);

    private InboundMessage messageWithReplyMode(String replyMode) {
        return new InboundMessage("msg-1", botId, source, new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of("reply_mode", replyMode));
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
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(messageWithReplyMode("callback")));

        mockMvc.perform(post("/v1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotImplemented());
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
