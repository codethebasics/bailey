package io.sector7.bailey.adapters.channel.evolution;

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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvolutionChannelAdapterTest {

    private static final String API_KEY = "test-evolution-key";

    private WireMockServer wireMock;
    private ChannelPort adapter;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        adapter = new EvolutionChannelAdapter(
                new BotId("exemplo"), "minha-instancia", API_KEY, wireMock.baseUrl(), RestClient.create(), new com.fasterxml.jackson.databind.ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void kindIsEvolution() {
        assertThat(adapter.kind()).isEqualTo("evolution");
    }

    @Test
    void parseWebhookNormalizesATextMessage() {
        RawRequest request = jsonRequest(TEXT_MESSAGE_PAYLOAD);

        List<InboundMessage> messages = adapter.parseWebhook(request);

        assertThat(messages).hasSize(1);
        InboundMessage message = messages.get(0);
        assertThat(message.id()).isEqualTo("3EB0C767D26B8B5A1C2F");
        assertThat(message.botId()).isEqualTo(new BotId("exemplo"));
        assertThat(message.source().kind()).isEqualTo("evolution");
        assertThat(message.source().channelAccountId()).isEqualTo("minha-instancia");
        assertThat(message.contact().externalId()).isEqualTo("5531994359434@s.whatsapp.net");
        assertThat(message.contact().phone()).isEqualTo("5531994359434");
        assertThat(message.contact().name()).isEqualTo("João da Silva");
        assertThat(message.type()).isEqualTo(MessageType.TEXT);
        assertThat(message.text()).isEqualTo("Hi!");
    }

    @Test
    void parseWebhookReadsExtendedTextMessages() {
        RawRequest request = jsonRequest(EXTENDED_TEXT_MESSAGE_PAYLOAD);

        List<InboundMessage> messages = adapter.parseWebhook(request);

        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).text()).isEqualTo("respondendo algo");
    }

    @Test
    void parseWebhookIgnoresEventsOtherThanMessagesUpsert() {
        RawRequest request = jsonRequest("""
                { "event": "connection.update", "instance": "minha-instancia", "data": {} }
                """);

        assertThat(adapter.parseWebhook(request)).isEmpty();
    }

    @Test
    void parseWebhookIgnoresMessagesSentByTheBotItself() {
        String payload = TEXT_MESSAGE_PAYLOAD.replace("\"fromMe\": false", "\"fromMe\": true");

        assertThat(adapter.parseWebhook(jsonRequest(payload))).isEmpty();
    }

    @Test
    void parseWebhookIgnoresGroupMessages() {
        String payload = TEXT_MESSAGE_PAYLOAD.replace("5531994359434@s.whatsapp.net", "123456-group@g.us");

        assertThat(adapter.parseWebhook(jsonRequest(payload))).isEmpty();
    }

    @Test
    void parseWebhookDecodesInlineBase64Media() {
        RawRequest request = jsonRequest(IMAGE_MESSAGE_WITH_BASE64_PAYLOAD);

        List<InboundMessage> messages = adapter.parseWebhook(request);

        InboundMessage message = messages.get(0);
        assertThat(message.type()).isEqualTo(MessageType.IMAGE);
        assertThat(message.media().mimeType()).isEqualTo("image/jpeg");
        assertThat(message.media().data()).isEqualTo("fake-image-bytes".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void parseWebhookRejectsMediaWithoutInlineBase64() {
        String payload = IMAGE_MESSAGE_WITH_BASE64_PAYLOAD.replace(
                "\"base64\": \"" + java.util.Base64.getEncoder().encodeToString("fake-image-bytes".getBytes(StandardCharsets.UTF_8)) + "\"", "\"base64\": \"\"");

        assertThatThrownBy(() -> adapter.parseWebhook(jsonRequest(payload))).isInstanceOf(ValidationException.class);
    }

    @Test
    void parseWebhookRejectsAMalformedBody() {
        assertThatThrownBy(() -> adapter.parseWebhook(jsonRequest("nao e json")))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void verifyWebhookAcceptsTheConfiguredApiKeyHeader() {
        RawRequest request = new RawRequest(Map.of("apikey", API_KEY), "{}".getBytes(StandardCharsets.UTF_8));

        assertThat(adapter.verifyWebhook(request)).isTrue();
    }

    @Test
    void verifyWebhookAcceptsTheHeaderRegardlessOfCase() {
        RawRequest request = new RawRequest(Map.of("ApiKey", API_KEY), "{}".getBytes(StandardCharsets.UTF_8));

        assertThat(adapter.verifyWebhook(request)).isTrue();
    }

    @Test
    void verifyWebhookRejectsAWrongApiKey() {
        RawRequest request = new RawRequest(Map.of("apikey", "chave-errada"), "{}".getBytes(StandardCharsets.UTF_8));

        assertThat(adapter.verifyWebhook(request)).isFalse();
    }

    @Test
    void verifyWebhookRejectsAMissingHeader() {
        RawRequest request = new RawRequest(Map.of(), "{}".getBytes(StandardCharsets.UTF_8));

        assertThat(adapter.verifyWebhook(request)).isFalse();
    }

    @Test
    void sendPostsFreeTextToTheInstanceAndReturnsTheProviderMessageId() {
        wireMock.stubFor(post(urlEqualTo("/message/sendText/minha-instancia"))
                .withHeader("apikey", equalTo(API_KEY))
                .withRequestBody(equalToJson("""
                        { "number": "5531994359434", "text": "ola" }
                        """))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                { "key": { "id": "wamid.OUT1" } }
                                """)));

        ContactRef to = new ContactRef("5531994359434@s.whatsapp.net", "5531994359434", "João da Silva");
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), null);

        SendResult result = adapter.send(to, List.of(new ReplyPart.Text("ola")), ctx);

        assertThat(result.success()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("wamid.OUT1");
    }

    @Test
    void sendReturnsAFailedResultWhenTheInstanceRejectsTheRequest() {
        wireMock.stubFor(post(urlEqualTo("/message/sendText/minha-instancia"))
                .willReturn(aResponse().withStatus(401).withBody("{\"message\":\"invalid apikey\"}")));

        ContactRef to = new ContactRef("5531994359434@s.whatsapp.net", "5531994359434", null);
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), null);

        SendResult result = adapter.send(to, List.of(new ReplyPart.Text("ola")), ctx);

        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("invalid apikey");
    }

    @Test
    void sendRejectsReplyPartsOtherThanText() {
        ContactRef to = new ContactRef("5531994359434@s.whatsapp.net", "5531994359434", null);
        SendContext ctx = new SendContext(new BotId("exemplo"), new ConversationId(UUID.randomUUID()), null);

        assertThatThrownBy(() -> adapter.send(to, List.of(new ReplyPart.Template("t", "pt_BR", List.of())), ctx))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static RawRequest jsonRequest(String json) {
        return new RawRequest(Map.of(), json.getBytes(StandardCharsets.UTF_8));
    }

    private static final String TEXT_MESSAGE_PAYLOAD = """
            {
              "event": "messages.upsert",
              "instance": "minha-instancia",
              "data": {
                "key": { "remoteJid": "5531994359434@s.whatsapp.net", "fromMe": false, "id": "3EB0C767D26B8B5A1C2F" },
                "pushName": "João da Silva",
                "message": { "conversation": "Hi!" },
                "messageTimestamp": "1764590400"
              }
            }
            """;

    private static final String EXTENDED_TEXT_MESSAGE_PAYLOAD = """
            {
              "event": "messages.upsert",
              "instance": "minha-instancia",
              "data": {
                "key": { "remoteJid": "5531994359434@s.whatsapp.net", "fromMe": false, "id": "3EB0C767D26B8B5A1C2G" },
                "pushName": "João da Silva",
                "message": { "extendedTextMessage": { "text": "respondendo algo" } },
                "messageTimestamp": "1764590400"
              }
            }
            """;

    private static final String IMAGE_MESSAGE_WITH_BASE64_PAYLOAD = """
            {
              "event": "messages.upsert",
              "instance": "minha-instancia",
              "data": {
                "key": { "remoteJid": "5531994359434@s.whatsapp.net", "fromMe": false, "id": "3EB0C767D26B8B5A1C2H" },
                "pushName": "João da Silva",
                "message": {
                  "imageMessage": { "mimetype": "image/jpeg", "caption": "" },
                  "base64": "%s"
                },
                "messageTimestamp": "1764590400"
              }
            }
            """.formatted(java.util.Base64.getEncoder().encodeToString("fake-image-bytes".getBytes(StandardCharsets.UTF_8)));
}
