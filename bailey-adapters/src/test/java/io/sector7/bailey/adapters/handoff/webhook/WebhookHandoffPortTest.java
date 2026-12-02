package io.sector7.bailey.adapters.handoff.webhook;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookHandoffPortTest {

    private static final String SECRET = "test-webhook-secret";
    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private WireMockServer wireMock;
    private WebhookHandoffPort port;

    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationSnapshot conversation = new ConversationSnapshot(
            ConversationId.newId(), botId, new ContactRef("5561999990000", "5561999990000", "Ana"), List.of("oi", "preciso de ajuda"));

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        port = new WebhookHandoffPort(RestClient.create(), wireMock.baseUrl() + "/handoffs", SECRET, new ObjectMapper(), CLOCK);
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void openPostsASignedRequestAndReturnsATicket() {
        wireMock.stubFor(post(urlEqualTo("/handoffs")).willReturn(aResponse().withStatus(200)));
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");

        HandoffTicket ticket = port.open(conversation, decision);

        assertThat(ticket.botId()).isEqualTo(botId);
        assertThat(ticket.conversationId()).isEqualTo(conversation.id());
        assertThat(ticket.department()).isEqualTo("vendas");
        wireMock.verify(postRequestedFor(urlEqualTo("/handoffs"))
                .withHeader("X-Bailey-Event-Id", equalTo(ticket.id()))
                .withHeader("X-Bailey-Timestamp", equalTo(String.valueOf(NOW.getEpochSecond()))));

        LoggedRequest received = wireMock.findAll(postRequestedFor(urlEqualTo("/handoffs"))).get(0);
        assertThat(received.getHeader("X-Bailey-Signature"))
                .isEqualTo(expectedSignature(received.getHeader("X-Bailey-Timestamp"), received.getBodyAsString()));
    }

    @Test
    void openPayloadCarriesTheHandoffAndConversationData() {
        wireMock.stubFor(post(urlEqualTo("/handoffs")).willReturn(aResponse().withStatus(200)));
        HandoffDecision decision = new HandoffDecision(HandoffReason.KB_MISS, "sem evidencia", null);

        HandoffTicket ticket = port.open(conversation, decision);

        wireMock.verify(postRequestedFor(urlEqualTo("/handoffs"))
                .withRequestBody(matchingJsonPath("$.event", equalTo("handoff.opened")))
                .withRequestBody(matchingJsonPath("$.ticket_id", equalTo(ticket.id())))
                .withRequestBody(matchingJsonPath("$.bot_id", equalTo(botId.value())))
                .withRequestBody(matchingJsonPath(
                        "$.conversation_id", equalTo(conversation.id().value().toString())))
                .withRequestBody(matchingJsonPath("$.reason", equalTo("KB_MISS")))
                .withRequestBody(matchingJsonPath("$.summary", equalTo("sem evidencia")))
                .withRequestBody(matchingJsonPath("$.contact.external_id", equalTo("5561999990000"))));
    }

    @Test
    void openThrowsTransientExceptionOnServerError() {
        wireMock.stubFor(post(urlEqualTo("/handoffs")).willReturn(aResponse().withStatus(503)));
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);

        assertThatThrownBy(() -> port.open(conversation, decision)).isInstanceOf(TransientException.class);
    }

    @Test
    void openThrowsPermanentExceptionOnClientError() {
        wireMock.stubFor(post(urlEqualTo("/handoffs")).willReturn(aResponse().withStatus(401)));
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);

        assertThatThrownBy(() -> port.open(conversation, decision)).isInstanceOf(PermanentException.class);
    }

    @Test
    void forwardUserMessagePostsASignedRequestWithTheMessageText() {
        wireMock.stubFor(post(urlEqualTo("/handoffs")).willReturn(aResponse().withStatus(200)));
        HandoffTicket ticket = new HandoffTicket("ticket-1", botId, conversation.id(), "vendas");
        InboundMessage message = new InboundMessage("msg-1", botId, new SourceRef("whatsapp-cloud", "123", null),
                conversation.contact(), null, MessageType.TEXT, "ainda estou aqui", null, NOW, Map.of());

        port.forwardUserMessage(ticket, message);

        wireMock.verify(postRequestedFor(urlEqualTo("/handoffs"))
                .withHeader("X-Bailey-Event-Id", equalTo(message.id()))
                .withRequestBody(matchingJsonPath("$.event", equalTo("handoff.message")))
                .withRequestBody(matchingJsonPath("$.ticket_id", equalTo(ticket.id())))
                .withRequestBody(matchingJsonPath("$.text", equalTo("ainda estou aqui"))));
    }

    private static String expectedSignature(String timestamp, String body) {
        return "sha256=" + HexFormat.of().formatHex(sign((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] sign(byte[] bytes) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(bytes);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
