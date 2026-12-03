package io.sector7.bailey.app.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CallbackNotifierTest {

    private static final String SECRET = "test-callback-secret";
    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private WireMockServer wireMock;
    private CallbackNotifier notifier;
    private final HandleInboundMessage handleInboundMessage = mock(HandleInboundMessage.class);
    private final BotConfig botConfig = mock(BotConfig.class);

    private final BotId botId = new BotId("clinica-sorriso");
    private final InboundMessage message = new InboundMessage("msg-1", botId, new SourceRef("http", null, null),
            new ContactRef("5561999990000", null, "Ana"), null, MessageType.TEXT, "oi", null, NOW, Map.of());

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        notifier = new CallbackNotifier(RestClient.create(), new ObjectMapper(), CLOCK, SECRET, Runnable::run);
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void deliverAsyncRunsThePipelineAndPostsTheSignedReplyToTheCallbackUrl() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));
        OutboundReply reply = new OutboundReply(ConversationId.newId(), List.of(new ReplyPart.Text("Atendemos sim!")), null, List.of());
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig), eq(true), anyString())).thenReturn(Optional.of(reply));

        notifier.deliverAsync(wireMock.baseUrl() + "/hooks", message, "trace-1", botConfig, handleInboundMessage);

        wireMock.verify(postRequestedFor(urlEqualTo("/hooks"))
                .withHeader("X-Bailey-Event-Id", equalTo("msg-1"))
                .withHeader("X-Bailey-Timestamp", equalTo(String.valueOf(NOW.getEpochSecond())))
                .withRequestBody(matchingJsonPath("$.conversation_id", equalTo(reply.conversationId().value().toString())))
                .withRequestBody(matchingJsonPath("$.messages[0].text", equalTo("Atendemos sim!"))));

        LoggedRequest received = wireMock.findAll(postRequestedFor(urlEqualTo("/hooks"))).get(0);
        assertThat(received.getHeader("X-Bailey-Signature")).isEqualTo(expectedSignature(received.getBodyAsString()));
    }

    @Test
    void deliverAsyncDeliversNothingWhenThePipelineReturnsEmpty() {
        // vazio aqui significa BlockSilently (nada a entregar) OU que o turno foi
        // deferido pro Buffer (ProcessBufferedTurnHandler entrega mais tarde, nao
        // deliverAsync) - nos dois casos, nenhum POST deve sair daqui.
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig), eq(true), anyString())).thenReturn(Optional.empty());

        notifier.deliverAsync(wireMock.baseUrl() + "/hooks", message, "trace-1", botConfig, handleInboundMessage);

        wireMock.verify(0, postRequestedFor(urlEqualTo("/hooks")));
    }

    @Test
    void deliverAsyncDoesNotPropagateExceptionsFromThePipeline() {
        when(handleInboundMessage.handle(any(), anyString(), any(), eq(true), anyString())).thenThrow(new RuntimeException("falha no pipeline"));

        notifier.deliverAsync("http://localhost:1/unreachable", message, "trace-1", botConfig, handleInboundMessage);
        // nao lanca - so loga; o executor sincrono (Runnable::run) deste teste garante
        // que, se a excecao escapasse, o teste falharia aqui mesmo.
    }

    @Test
    void deliverAsyncDoesNotPropagateExceptionsFromAFailedHttpCall() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(500)));
        when(handleInboundMessage.handle(eq(message), anyString(), eq(botConfig), eq(true), anyString()))
                .thenReturn(Optional.of(new OutboundReply(ConversationId.newId(), List.of(), null, List.of())));

        notifier.deliverAsync(wireMock.baseUrl() + "/hooks", message, "trace-1", botConfig, handleInboundMessage);
        // nao lanca - so loga a falha de entrega.
    }

    @Test
    void deliverComputedReplyPostsTheSignedReplyWithoutRunningThePipelineAgain() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));
        OutboundReply reply = new OutboundReply(ConversationId.newId(), List.of(new ReplyPart.Text("Oi! Tudo sim.")), null, List.of());

        notifier.deliverComputedReply(wireMock.baseUrl() + "/hooks", "msg-combined-1", reply);

        wireMock.verify(postRequestedFor(urlEqualTo("/hooks"))
                .withHeader("X-Bailey-Event-Id", equalTo("msg-combined-1"))
                .withRequestBody(matchingJsonPath("$.messages[0].text", equalTo("Oi! Tudo sim."))));
        org.mockito.Mockito.verifyNoInteractions(handleInboundMessage);
    }

    private static String expectedSignature(String body) {
        String timestamp = String.valueOf(NOW.getEpochSecond());
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
