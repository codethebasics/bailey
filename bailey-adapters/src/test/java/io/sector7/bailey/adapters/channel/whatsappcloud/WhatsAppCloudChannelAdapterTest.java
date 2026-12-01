package io.sector7.bailey.adapters.channel.whatsappcloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;
import io.sector7.bailey.core.port.ValidationException;
import io.sector7.bailey.core.domain.ConversationId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WhatsAppCloudChannelAdapterTest {

    private static final String APP_SECRET = "test-app-secret";
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private WireMockServer wireMock;
    private ChannelPort adapter;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        RestClient restClient = RestClient.create();
        adapter = new WhatsAppCloudChannelAdapter(
                new BotId("exemplo"), "123456123", "test-access-token", APP_SECRET, "v21.0",
                restClient, new ObjectMapper(), CLOCK);
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void kindIsWhatsappCloud() {
        assertThat(adapter.kind()).isEqualTo("whatsapp-cloud");
    }

    @Test
    void parseWebhookNormalizesATextMessage() {
        RawRequest request = jsonRequest(TEXT_MESSAGE_PAYLOAD);

        List<InboundMessage> messages = adapter.parseWebhook(request);

        assertThat(messages).hasSize(1);
        InboundMessage message = messages.get(0);
        assertThat(message.id()).isEqualTo("wamid.ABGGFlCGg0cvAgo-sJQh43L5Pe4W");
        assertThat(message.botId()).isEqualTo(new BotId("exemplo"));
        assertThat(message.source().kind()).isEqualTo("whatsapp-cloud");
        assertThat(message.source().channelAccountId()).isEqualTo("123456123");
        assertThat(message.contact().externalId()).isEqualTo("16315551234");
        assertThat(message.contact().phone()).isEqualTo("16315551234");
        assertThat(message.contact().name()).isEqualTo("Kerry Fisher");
        assertThat(message.type()).isEqualTo(MessageType.TEXT);
        assertThat(message.text()).isEqualTo("Hello this is an answer");
        assertThat(message.media()).isNull();
        assertThat(message.timestamp()).isEqualTo(Instant.ofEpochSecond(1603059201L));
    }

    @Test
    void parseWebhookBuildsAMediaReferenceFromTheIdWhenThePayloadHasNoDirectUrl() {
        RawRequest request = jsonRequest(IMAGE_MESSAGE_WITHOUT_URL_PAYLOAD);

        List<InboundMessage> messages = adapter.parseWebhook(request);

        InboundMessage message = messages.get(0);
        assertThat(message.type()).isEqualTo(MessageType.IMAGE);
        assertThat(message.media()).isNotNull();
        assertThat(message.media().mimeType()).isEqualTo("image/jpeg");
        assertThat(message.media().url().toString()).isEqualTo("https://graph.facebook.com/v21.0/media-id-123");
        assertThat(message.media().downloadAuthorization()).isEqualTo("Bearer test-access-token");
    }

    @Test
    void parseWebhookNormalizesAnAudioMessage() {
        RawRequest request = jsonRequest(AUDIO_MESSAGE_PAYLOAD);

        List<InboundMessage> messages = adapter.parseWebhook(request);

        InboundMessage message = messages.get(0);
        assertThat(message.type()).isEqualTo(MessageType.AUDIO);
        assertThat(message.media().mimeType()).isEqualTo("audio/ogg; codecs=opus");
        assertThat(message.media().url().toString()).isEqualTo("https://graph.facebook.com/v21.0/media-id-audio-1");
    }

    @Test
    void parseWebhookRejectsAMalformedBody() {
        RawRequest request = new RawRequest(Map.of(), "not json".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> adapter.parseWebhook(request)).isInstanceOf(ValidationException.class);
    }

    @Test
    void parseWebhookRejectsAnUnsupportedMessageType() {
        String payload = TEXT_MESSAGE_PAYLOAD.replace("\"type\": \"text\"", "\"type\": \"sticker\"");
        RawRequest request = jsonRequest(payload);

        assertThatThrownBy(() -> adapter.parseWebhook(request)).isInstanceOf(ValidationException.class);
    }

    @Test
    void verifyWebhookAcceptsAValidSignature() {
        byte[] body = TEXT_MESSAGE_PAYLOAD.getBytes(StandardCharsets.UTF_8);
        RawRequest request = new RawRequest(Map.of("X-Hub-Signature-256", sign(body)), body);

        assertThat(adapter.verifyWebhook(request)).isTrue();
    }

    @Test
    void verifyWebhookAcceptsTheHeaderRegardlessOfCase() {
        byte[] body = TEXT_MESSAGE_PAYLOAD.getBytes(StandardCharsets.UTF_8);
        RawRequest request = new RawRequest(Map.of("x-hub-signature-256", sign(body)), body);

        assertThat(adapter.verifyWebhook(request)).isTrue();
    }

    @Test
    void verifyWebhookRejectsAWrongSignature() {
        byte[] body = TEXT_MESSAGE_PAYLOAD.getBytes(StandardCharsets.UTF_8);
        RawRequest request = new RawRequest(Map.of("X-Hub-Signature-256", "sha256=" + "00".repeat(32)), body);

        assertThat(adapter.verifyWebhook(request)).isFalse();
    }

    @Test
    void verifyWebhookRejectsAMissingHeader() {
        RawRequest request = new RawRequest(Map.of(), TEXT_MESSAGE_PAYLOAD.getBytes(StandardCharsets.UTF_8));

        assertThat(adapter.verifyWebhook(request)).isFalse();
    }

    @Test
    void sendPostsFreeTextToTheGraphApiWhenWithinThe24hWindow() {
        wireMock.stubFor(post(urlEqualTo("/v21.0/123456123/messages"))
                .withHeader("Authorization", equalTo("Bearer test-access-token"))
                .withRequestBody(equalToJson("""
                        {
                          "messaging_product": "whatsapp",
                          "recipient_type": "individual",
                          "to": "16315551234",
                          "type": "text",
                          "text": { "body": "ola" }
                        }
                        """))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                { "messages": [ { "id": "wamid.OUT1" } ] }
                                """)));

        adapter = adapterPointingAt(wireMock.baseUrl());
        ContactRef to = new ContactRef("16315551234", "16315551234", "Kerry Fisher");
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), NOW.minusSeconds(60));

        SendResult result = adapter.send(to, List.of(new ReplyPart.Text("ola")), ctx);

        assertThat(result.success()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("wamid.OUT1");
        assertThat(result.error()).isNull();
    }

    @Test
    void sendRejectsFreeTextWhenOutsideThe24hWindow() {
        adapter = adapterPointingAt(wireMock.baseUrl());
        ContactRef to = new ContactRef("16315551234", "16315551234", null);
        SendContext ctx = new SendContext(
                new BotId("exemplo"), new ConversationId(UUID.randomUUID()), NOW.minus(Duration.ofHours(24).plusSeconds(1)));

        SendResult result = adapter.send(to, List.of(new ReplyPart.Text("ola")), ctx);

        assertThat(result.success()).isFalse();
        assertThat(result.error()).containsIgnoringCase("janela").containsIgnoringCase("template");
        wireMock.verify(0, postRequestedFor(urlEqualTo("/v21.0/123456123/messages")));
    }

    @Test
    void sendRejectsFreeTextWhenTheLastInboundMessageIsUnknown() {
        adapter = adapterPointingAt(wireMock.baseUrl());
        ContactRef to = new ContactRef("16315551234", "16315551234", null);
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), null);

        SendResult result = adapter.send(to, List.of(new ReplyPart.Text("ola")), ctx);

        assertThat(result.success()).isFalse();
    }

    @Test
    void sendReturnsAFailedResultWhenTheGraphApiRejectsTheRequest() {
        wireMock.stubFor(post(urlEqualTo("/v21.0/123456123/messages"))
                .willReturn(aResponse().withStatus(401).withBody("{\"error\":{\"message\":\"invalid token\"}}")));

        adapter = adapterPointingAt(wireMock.baseUrl());
        ContactRef to = new ContactRef("16315551234", "16315551234", null);
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), NOW.minusSeconds(60));

        SendResult result = adapter.send(to, List.of(new ReplyPart.Text("ola")), ctx);

        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("invalid token");
    }

    @Test
    void sendPostsATemplateEvenOutsideThe24hWindow() {
        wireMock.stubFor(post(urlEqualTo("/v21.0/123456123/messages"))
                .withRequestBody(equalToJson("""
                        {
                          "messaging_product": "whatsapp",
                          "recipient_type": "individual",
                          "to": "16315551234",
                          "type": "template",
                          "template": {
                            "name": "confirmacao_pedido",
                            "language": { "code": "pt_BR" },
                            "components": [
                              {
                                "type": "body",
                                "parameters": [ { "type": "text", "text": "Bruno" }, { "type": "text", "text": "123" } ]
                              }
                            ]
                          }
                        }
                        """, true, true))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                { "messages": [ { "id": "wamid.TPL1" } ] }
                                """)));

        adapter = adapterPointingAt(wireMock.baseUrl());
        ContactRef to = new ContactRef("16315551234", "16315551234", null);
        SendContext ctx = new SendContext(
                new BotId("exemplo"), new ConversationId(UUID.randomUUID()), NOW.minus(Duration.ofDays(10)));

        SendResult result = adapter.send(
                to, List.of(new ReplyPart.Template("confirmacao_pedido", "pt_BR", List.of("Bruno", "123"))), ctx);

        assertThat(result.success()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("wamid.TPL1");
    }

    @Test
    void sendRejectsReplyPartsOtherThanTextOrTemplate() {
        ContactRef to = new ContactRef("16315551234", "16315551234", null);
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), NOW);

        assertThatThrownBy(() -> adapter.send(to, List.of(new ReplyPart.Buttons("oi", List.of())), ctx))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private ChannelPort adapterPointingAt(String baseUrl) {
        return new WhatsAppCloudChannelAdapter(
                new BotId("exemplo"), "123456123", "test-access-token", APP_SECRET, "v21.0", baseUrl,
                RestClient.create(), new ObjectMapper(), CLOCK);
    }

    private static RawRequest jsonRequest(String json) {
        return new RawRequest(Map.of(), json.getBytes(StandardCharsets.UTF_8));
    }

    private static String sign(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static final String TEXT_MESSAGE_PAYLOAD = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "WHATSAPP_BUSINESS_ACCOUNT_ID",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "16505551111",
                          "phone_number_id": "123456123"
                        },
                        "contacts": [
                          { "profile": { "name": "Kerry Fisher" }, "wa_id": "16315551234" }
                        ],
                        "messages": [
                          {
                            "from": "16315551234",
                            "id": "wamid.ABGGFlCGg0cvAgo-sJQh43L5Pe4W",
                            "timestamp": "1603059201",
                            "text": { "body": "Hello this is an answer" },
                            "type": "text"
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

    private static final String IMAGE_MESSAGE_WITHOUT_URL_PAYLOAD = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "WHATSAPP_BUSINESS_ACCOUNT_ID",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": { "display_phone_number": "16505551111", "phone_number_id": "123456123" },
                        "contacts": [ { "profile": { "name": "Kerry Fisher" }, "wa_id": "16315551234" } ],
                        "messages": [
                          {
                            "from": "16315551234",
                            "id": "wamid.IMG1",
                            "timestamp": "1603059201",
                            "type": "image",
                            "image": { "mime_type": "image/jpeg", "sha256": "abc123", "id": "media-id-123" }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

    private static final String AUDIO_MESSAGE_PAYLOAD = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "WHATSAPP_BUSINESS_ACCOUNT_ID",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": { "display_phone_number": "16505551111", "phone_number_id": "123456123" },
                        "contacts": [ { "profile": { "name": "Kerry Fisher" }, "wa_id": "16315551234" } ],
                        "messages": [
                          {
                            "from": "16315551234",
                            "id": "wamid.AUD1",
                            "timestamp": "1603059201",
                            "type": "audio",
                            "audio": { "mime_type": "audio/ogg; codecs=opus", "sha256": "def456", "id": "media-id-audio-1", "voice": true }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;
}
