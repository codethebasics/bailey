package io.sector7.bailey.adapters.channel.whatsappcloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ChannelCapabilities;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;
import io.sector7.bailey.core.port.ValidationException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * ChannelPort para o WhatsApp Cloud API da Meta (ARCHITECTURE.md secao 7,
 * M2). Uma instancia = uma conta/numero (phoneNumberId) = um bot; o
 * mapeamento varios-numeros-para-varios-bots e o escopo de
 * feature/channel-config-whatsappcloud, nao deste adaptador.
 *
 * <p>Escopo deste item: parseWebhook (texto, imagem, audio, documento),
 * verifyWebhook (X-Hub-Signature-256) e send de mensagem de texto livre
 * ou template aprovado, respeitando a janela de 24h (ARCHITECTURE.md
 * secao 6.7). Botoes e listas ficam para um item futuro - por isso
 * capabilities() so marca templates como suportado.
 */
public final class WhatsAppCloudChannelAdapter implements ChannelPort {

    private static final String KIND = "whatsapp-cloud";
    private static final String SIGNATURE_HEADER = "X-Hub-Signature-256";
    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final Duration MESSAGING_WINDOW = Duration.ofHours(24);

    private final BotId botId;
    private final String phoneNumberId;
    private final String accessToken;
    private final String appSecret;
    private final String apiVersion;
    private final String graphBaseUrl;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public WhatsAppCloudChannelAdapter(
            BotId botId,
            String phoneNumberId,
            String accessToken,
            String appSecret,
            String apiVersion,
            RestClient restClient,
            ObjectMapper objectMapper,
            Clock clock) {
        this(botId, phoneNumberId, accessToken, appSecret, apiVersion, "https://graph.facebook.com",
                restClient, objectMapper, clock);
    }

    /**
     * graphBaseUrl e parametro (nao constante) para o teste conseguir
     * apontar para o WireMock em vez da Graph API de verdade - uma URI
     * absoluta no RestClient.post().uri(...) ignora qualquer baseUrl
     * configurado no RestClient (confirmado batendo de fato na Graph API
     * real num teste antes desse ajuste).
     */
    public WhatsAppCloudChannelAdapter(
            BotId botId,
            String phoneNumberId,
            String accessToken,
            String appSecret,
            String apiVersion,
            String graphBaseUrl,
            RestClient restClient,
            ObjectMapper objectMapper,
            Clock clock) {
        this.botId = Objects.requireNonNull(botId, "botId");
        this.phoneNumberId = requireNonBlank(phoneNumberId, "phoneNumberId");
        this.accessToken = requireNonBlank(accessToken, "accessToken");
        this.appSecret = requireNonBlank(appSecret, "appSecret");
        this.apiVersion = requireNonBlank(apiVersion, "apiVersion");
        this.graphBaseUrl = requireNonBlank(graphBaseUrl, "graphBaseUrl");
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public List<InboundMessage> parseWebhook(RawRequest request) {
        Objects.requireNonNull(request, "request");

        JsonNode root;
        try {
            root = objectMapper.readTree(request.body());
        } catch (Exception e) {
            throw new ValidationException("Corpo do webhook nao e um JSON valido", e);
        }

        List<InboundMessage> messages = new ArrayList<>();
        for (JsonNode entry : root.path("entry")) {
            for (JsonNode change : entry.path("changes")) {
                JsonNode value = change.path("value");
                JsonNode contacts = value.path("contacts");
                for (JsonNode messageNode : value.path("messages")) {
                    messages.add(toInboundMessage(messageNode, contacts));
                }
            }
        }
        return List.copyOf(messages);
    }

    @Override
    public boolean verifyWebhook(RawRequest request) {
        Objects.requireNonNull(request, "request");

        String header = findHeader(request.headers(), SIGNATURE_HEADER);
        if (header == null || !header.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }

        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(header.substring(SIGNATURE_PREFIX.length()));
        } catch (IllegalArgumentException invalidHex) {
            return false;
        }

        byte[] expected = hmacSha256(request.body(), appSecret);
        return MessageDigest.isEqual(expected, provided);
    }

    @Override
    public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(parts, "parts");
        Objects.requireNonNull(ctx, "ctx");
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("parts nao pode ser vazio");
        }

        String phone = to.phone();
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("ContactRef.phone e obrigatorio para enviar via WhatsApp Cloud API");
        }

        if (parts.size() == 1 && parts.get(0) instanceof ReplyPart.Template template) {
            return sendTemplate(phone, template);
        }

        if (!withinMessagingWindow(ctx)) {
            return new SendResult(false, null,
                    "Fora da janela de 24h do WhatsApp (ou ultima mensagem do contato desconhecida) - "
                            + "envie um ReplyPart.Template aprovado em vez de texto livre");
        }

        return sendText(phone, asFreeText(parts));
    }

    @Override
    public ChannelCapabilities capabilities() {
        return new ChannelCapabilities(false, false, true);
    }

    /**
     * Sem lastInboundMessageAt (desconhecido) e tratado como fora da
     * janela - mandar texto livre sem certeza da janela e garantia de
     * rejeicao pela Meta (erro 131047); o lado seguro e exigir template.
     */
    private boolean withinMessagingWindow(SendContext ctx) {
        Instant lastInboundMessageAt = ctx.lastInboundMessageAt();
        if (lastInboundMessageAt == null) {
            return false;
        }
        return !clock.instant().isAfter(lastInboundMessageAt.plus(MESSAGING_WINDOW));
    }

    private SendResult sendText(String phone, String text) {
        Map<String, Object> body = Map.of(
                "messaging_product", "whatsapp",
                "recipient_type", "individual",
                "to", phone,
                "type", "text",
                "text", Map.of("body", text));
        return postMessage(body);
    }

    /**
     * Template funciona dentro ou fora da janela (so e obrigatorio fora
     * dela) - por isso nao passa por withinMessagingWindow. Components so
     * entra se houver parametros; templates sem variavel nao tem corpo
     * parametrizado.
     */
    private SendResult sendTemplate(String phone, ReplyPart.Template template) {
        Map<String, Object> templateBody = new LinkedHashMap<>();
        templateBody.put("name", template.name());
        templateBody.put("language", Map.of("code", template.language()));
        if (!template.params().isEmpty()) {
            List<Map<String, Object>> parameters = new ArrayList<>();
            for (String param : template.params()) {
                parameters.add(Map.of("type", "text", "text", param));
            }
            templateBody.put("components", List.of(Map.of("type", "body", "parameters", parameters)));
        }

        Map<String, Object> body = Map.of(
                "messaging_product", "whatsapp",
                "recipient_type", "individual",
                "to", phone,
                "type", "template",
                "template", templateBody);
        return postMessage(body);
    }

    private SendResult postMessage(Map<String, Object> body) {
        try {
            Map<?, ?> response = restClient.post()
                    .uri(graphBaseUrl + "/{version}/{phoneNumberId}/messages", apiVersion, phoneNumberId)
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            return new SendResult(true, extractProviderMessageId(response), null);
        } catch (RestClientResponseException e) {
            return new SendResult(false, null, e.getResponseBodyAsString());
        } catch (RestClientException e) {
            return new SendResult(false, null, e.getMessage());
        }
    }

    private InboundMessage toInboundMessage(JsonNode messageNode, JsonNode contacts) {
        String id = requireField(messageNode, "id");
        String from = requireField(messageNode, "from");
        Instant timestamp = parseTimestamp(requireField(messageNode, "timestamp"));
        MessageType type = parseMessageType(requireField(messageNode, "type"));

        ContactRef contact = new ContactRef(from, from, contactName(contacts, from));
        SourceRef source = new SourceRef(KIND, phoneNumberId, null);

        String text = null;
        MediaRef media = null;
        if (type == MessageType.TEXT) {
            text = requireField(messageNode.path("text"), "body");
        } else {
            media = toMediaRef(messageNode.path(messageNode.path("type").asText()));
        }

        return new InboundMessage(id, botId, source, contact, null, type, text, media, timestamp, Map.of());
    }

    /**
     * O payload traz um "id" de midia opaco sempre; o campo "url" direto
     * esta em rollout gradual da Meta (desde 12/11/2025) e pode nao estar
     * disponivel. Por isso a referencia usada aqui e sempre o endpoint de
     * consulta de midia da Graph API a partir do id - estavel independente
     * da conta ja ter recebido o rollout - e nao o "url" do payload (que,
     * de qualquer forma, tambem exige o access token para ser baixado).
     * Resolver essa referencia em bytes de fato e responsabilidade de quem
     * consome (SpeechToTextPort/VisionPort), nao deste adaptador - por
     * isso o access token vai em downloadAuthorization: tanto o lookup na
     * Graph API quanto a URL temporaria que ele devolve exigem esse mesmo
     * token para serem baixados.
     */
    private MediaRef toMediaRef(JsonNode mediaNode) {
        String mediaId = requireField(mediaNode, "id");
        String mimeType = requireField(mediaNode, "mime_type");
        URI url = URI.create(graphBaseUrl + "/" + apiVersion + "/" + mediaId);
        return new MediaRef(url, null, mimeType, null, "Bearer " + accessToken);
    }

    private static String contactName(JsonNode contacts, String waId) {
        for (JsonNode contact : contacts) {
            if (waId.equals(contact.path("wa_id").asText())) {
                JsonNode name = contact.path("profile").path("name");
                return name.isMissingNode() ? null : name.asText();
            }
        }
        return null;
    }

    private static String asFreeText(List<ReplyPart> parts) {
        List<String> texts = new ArrayList<>();
        for (ReplyPart part : parts) {
            if (!(part instanceof ReplyPart.Text text)) {
                throw new UnsupportedOperationException(
                        "WhatsAppCloudChannelAdapter so envia ReplyPart.Text (texto livre) ou um unico "
                                + "ReplyPart.Template (" + part.getClass().getSimpleName()
                                + " fica para um item futuro do checklist)");
            }
            texts.add(text.text());
        }
        if (texts.isEmpty()) {
            throw new IllegalArgumentException("parts nao pode ser vazio");
        }
        return String.join("\n\n", texts);
    }

    @SuppressWarnings("unchecked")
    private static String extractProviderMessageId(Map<?, ?> response) {
        if (response == null) {
            return null;
        }
        Object messagesObj = response.get("messages");
        if (!(messagesObj instanceof List<?> messages) || messages.isEmpty()) {
            return null;
        }
        Object first = messages.get(0);
        if (!(first instanceof Map<?, ?> firstMessage)) {
            return null;
        }
        Object id = firstMessage.get("id");
        return id == null ? null : id.toString();
    }

    private static byte[] hmacSha256(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao calcular HMAC-SHA256", e);
        }
    }

    private static String findHeader(Map<String, String> headers, String name) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String requireField(JsonNode node, String fieldName) {
        JsonNode field = node.path(fieldName);
        if (field.isMissingNode() || field.isNull() || field.asText().isBlank()) {
            throw new ValidationException("Campo obrigatorio ausente no payload do WhatsApp Cloud API: " + fieldName);
        }
        return field.asText();
    }

    private static Instant parseTimestamp(String timestamp) {
        try {
            return Instant.ofEpochSecond(Long.parseLong(timestamp));
        } catch (NumberFormatException e) {
            throw new ValidationException("messages[].timestamp nao e um epoch valido: " + timestamp, e);
        }
    }

    private static MessageType parseMessageType(String type) {
        return switch (type) {
            case "text" -> MessageType.TEXT;
            case "image" -> MessageType.IMAGE;
            case "audio" -> MessageType.AUDIO;
            case "document" -> MessageType.DOCUMENT;
            default -> throw new ValidationException("messages[].type nao suportado ainda: " + type);
        };
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName);
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " nao pode ser vazio");
        }
        return value;
    }
}
