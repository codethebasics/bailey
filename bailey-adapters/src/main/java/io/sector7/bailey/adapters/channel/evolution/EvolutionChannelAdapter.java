package io.sector7.bailey.adapters.channel.evolution;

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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * ChannelPort para a Evolution API (ARCHITECTURE.md secao 7, M2) - canal
 * WhatsApp "pessoal" via Baileys, self-hosted, contrato bem diferente do
 * WhatsApp Cloud API oficial (sem janela de 24h/templates - Baileys nao
 * tem esse conceito; autenticacao de webhook e um header estatico, nao
 * HMAC do corpo). Prova que ChannelPort aguenta um segundo provedor sem
 * mudar o core - feature/adapter-channel-evolution.
 *
 * <p>Uma instancia = uma "instance" Evolution = um bot, mesmo padrao do
 * WhatsAppCloudChannelAdapter.
 *
 * <p>Escopo deste item: parseWebhook (texto, imagem/audio so quando a
 * instancia envia base64 inline - ver {@link #toMediaRef}), verifyWebhook
 * (header apikey) e send de mensagem de texto livre.
 */
public final class EvolutionChannelAdapter implements ChannelPort {

    private static final String KIND = "evolution";
    private static final String API_KEY_HEADER = "apikey";
    private static final String MESSAGES_UPSERT_EVENT = "messages.upsert";

    private final BotId botId;
    private final String instanceName;
    private final String apiKey;
    private final String baseUrl;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public EvolutionChannelAdapter(
            BotId botId, String instanceName, String apiKey, String baseUrl,
            RestClient restClient, ObjectMapper objectMapper) {
        this.botId = Objects.requireNonNull(botId, "botId");
        this.instanceName = requireNonBlank(instanceName, "instanceName");
        this.apiKey = requireNonBlank(apiKey, "apiKey");
        this.baseUrl = requireNonBlank(baseUrl, "baseUrl");
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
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

        if (!MESSAGES_UPSERT_EVENT.equals(root.path("event").asText())) {
            // outros eventos (connection.update, messages.update etc.) nao sao mensagens novas.
            return List.of();
        }

        JsonNode data = root.path("data");
        if (data.path("key").path("fromMe").asBoolean(false)) {
            // eco da propria mensagem que o bot enviou - nao e entrada de verdade.
            return List.of();
        }

        String remoteJid = requireField(data.path("key"), "remoteJid");
        if (remoteJid.endsWith("@g.us")) {
            // mensagem de grupo - fora de escopo deste item.
            return List.of();
        }

        InboundMessage message = toInboundMessage(data, remoteJid);
        return List.of(message);
    }

    @Override
    public boolean verifyWebhook(RawRequest request) {
        Objects.requireNonNull(request, "request");
        String header = findHeader(request.headers(), API_KEY_HEADER);
        return header != null && java.security.MessageDigest.isEqual(
                header.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                apiKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Override
    public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(parts, "parts");
        Objects.requireNonNull(ctx, "ctx");

        String phone = to.phone();
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("ContactRef.phone e obrigatorio para enviar via Evolution API");
        }

        String text = asFreeText(parts);
        Map<String, Object> body = Map.of("number", phone, "text", text);

        try {
            Map<?, ?> response = restClient.post()
                    .uri(baseUrl + "/message/sendText/{instance}", instanceName)
                    .header(API_KEY_HEADER, apiKey)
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

    @Override
    public ChannelCapabilities capabilities() {
        // Baileys/Evolution nao tem o conceito de template aprovado fora da janela de
        // 24h (isso e exclusivo da API oficial do WhatsApp Business) - nem botoes/listas
        // neste item.
        return new ChannelCapabilities(false, false, false);
    }

    private InboundMessage toInboundMessage(JsonNode data, String remoteJid) {
        String id = requireField(data.path("key"), "id");
        Instant timestamp = parseTimestamp(data.path("messageTimestamp"));
        JsonNode messageNode = data.path("message");
        String name = data.path("pushName").isMissingNode() ? null : data.path("pushName").asText(null);

        ContactRef contact = new ContactRef(remoteJid, phoneOf(remoteJid), name);
        SourceRef source = new SourceRef(KIND, instanceName, null);

        if (messageNode.has("conversation")) {
            return new InboundMessage(id, botId, source, contact, null, MessageType.TEXT,
                    messageNode.path("conversation").asText(), null, timestamp, Map.of());
        }
        if (messageNode.has("extendedTextMessage")) {
            return new InboundMessage(id, botId, source, contact, null, MessageType.TEXT,
                    requireField(messageNode.path("extendedTextMessage"), "text"), null, timestamp, Map.of());
        }
        if (messageNode.has("imageMessage")) {
            return new InboundMessage(id, botId, source, contact, null, MessageType.IMAGE,
                    null, toMediaRef(messageNode, "imageMessage"), timestamp, Map.of());
        }
        if (messageNode.has("audioMessage")) {
            return new InboundMessage(id, botId, source, contact, null, MessageType.AUDIO,
                    null, toMediaRef(messageNode, "audioMessage"), timestamp, Map.of());
        }
        throw new ValidationException("message nao tem nenhum campo de conteudo reconhecido (conversation, "
                + "extendedTextMessage, imageMessage, audioMessage)");
    }

    /**
     * Mensagens de midia do protocolo Baileys chegam criptografadas (url
     * aponta para o CDN do WhatsApp, exige mediaKey/fileEncSha256 para
     * descriptografar) - nao e um GET simples como no WhatsApp Cloud API.
     * A Evolution resolve isso so quando a instancia esta configurada com
     * {@code webhook.base64=true}, mandando os bytes prontos em
     * {@code message.base64}; sem essa configuracao, so um id interno
     * ficaria disponivel, exigindo uma chamada POST (nao um GET) a
     * {@code /chat/getBase64FromMediaMessage/{instance}} - incompativel
     * com MediaRef.url (pensado para GET) e fora do escopo deste item.
     * Por isso: midia sem base64 inline falha alto e claro, em vez de
     * criar um MediaRef que ninguem consegue resolver depois.
     */
    private MediaRef toMediaRef(JsonNode messageNode, String mediaField) {
        String mimeType = requireField(messageNode.path(mediaField), "mimetype");
        String base64 = messageNode.path("base64").asText(null);
        if (base64 == null || base64.isBlank()) {
            throw new ValidationException(
                    "Mensagem de midia sem base64 inline - configure a instancia Evolution com "
                            + "webhook.base64=true (resolver via /chat/getBase64FromMediaMessage nao e suportado ainda)");
        }
        byte[] data = Base64.getDecoder().decode(base64);
        return new MediaRef(null, data, mimeType, null, null);
    }

    private static String phoneOf(String remoteJid) {
        int at = remoteJid.indexOf('@');
        return at >= 0 ? remoteJid.substring(0, at) : remoteJid;
    }

    private static String asFreeText(List<ReplyPart> parts) {
        List<String> texts = new ArrayList<>();
        for (ReplyPart part : parts) {
            if (!(part instanceof ReplyPart.Text text)) {
                throw new UnsupportedOperationException(
                        "EvolutionChannelAdapter so envia ReplyPart.Text (" + part.getClass().getSimpleName()
                                + " nao e suportado)");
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
        Object keyObj = response.get("key");
        if (!(keyObj instanceof Map<?, ?> key)) {
            return null;
        }
        Object id = key.get("id");
        return id == null ? null : id.toString();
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
            throw new ValidationException("Campo obrigatorio ausente no payload da Evolution API: " + fieldName);
        }
        return field.asText();
    }

    private static Instant parseTimestamp(JsonNode node) {
        try {
            return Instant.ofEpochSecond(Long.parseLong(node.asText()));
        } catch (NumberFormatException e) {
            throw new ValidationException("messageTimestamp nao e um epoch valido: " + node.asText(), e);
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName);
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " nao pode ser vazio");
        }
        return value;
    }
}
