package io.sector7.bailey.adapters.store.postgres;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;

import java.net.URI;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Serializa/desserializa OutboundReply para a coluna jsonb de
 * idempotency_keys. Nao usa anotacoes Jackson nos tipos do core (ReplyPart
 * etc.) - isso violaria a regra 1 do AGENTS.md (core so depende de
 * JDK/JSpecify); a traducao mora inteira aqui, no adaptador.
 */
final class OutboundReplyJsonCodec {

    private final ObjectMapper mapper;

    OutboundReplyJsonCodec(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    String encode(OutboundReply reply) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("conversationId", reply.conversationId().value().toString());
        root.put("messages", reply.messages().stream().map(this::encodePart).toList());
        root.put("handoff", reply.handoff() == null ? null : encodeHandoff(reply.handoff()));
        root.put("events", reply.events().stream().map(this::encodeEvent).toList());
        try {
            return mapper.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar OutboundReply", e);
        }
    }

    @SuppressWarnings("unchecked")
    OutboundReply decode(String json) {
        try {
            Map<String, Object> root = mapper.readValue(json, Map.class);

            ConversationId conversationId = new ConversationId(UUID.fromString((String) root.get("conversationId")));
            List<ReplyPart> messages = ((List<Map<String, Object>>) root.get("messages")).stream()
                    .map(this::decodePart).toList();
            Map<String, Object> handoffMap = (Map<String, Object>) root.get("handoff");
            HandoffDecision handoff = handoffMap == null ? null : decodeHandoff(handoffMap);
            List<DomainEvent> events = ((List<Map<String, Object>>) root.get("events")).stream()
                    .map(this::decodeEvent).toList();

            return new OutboundReply(conversationId, messages, handoff, events);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao desserializar OutboundReply: " + json, e);
        }
    }

    private Map<String, Object> encodePart(ReplyPart part) {
        Map<String, Object> m = new LinkedHashMap<>();
        switch (part) {
            case ReplyPart.Text t -> {
                m.put("kind", "text");
                m.put("text", t.text());
            }
            case ReplyPart.Buttons b -> {
                m.put("kind", "buttons");
                m.put("text", b.text());
                m.put("buttons", b.buttons().stream()
                        .map(btn -> Map.of("id", btn.id(), "label", btn.label())).toList());
            }
            case ReplyPart.ListMenu l -> {
                m.put("kind", "list_menu");
                m.put("text", l.text());
                m.put("sections", l.sections().stream().map(section -> {
                    Map<String, Object> s = new LinkedHashMap<>();
                    s.put("title", section.title());
                    s.put("items", section.items().stream().map(item -> {
                        Map<String, Object> i = new LinkedHashMap<>();
                        i.put("id", item.id());
                        i.put("title", item.title());
                        i.put("description", item.description());
                        return i;
                    }).toList());
                    return s;
                }).toList());
            }
            case ReplyPart.Template t -> {
                m.put("kind", "template");
                m.put("name", t.name());
                m.put("language", t.language());
                m.put("params", t.params());
            }
            case ReplyPart.Media med -> {
                m.put("kind", "media");
                m.put("mediaUrl", med.media().url() == null ? null : med.media().url().toString());
                m.put("mediaData", med.media().data() == null ? null : Base64.getEncoder().encodeToString(med.media().data()));
                m.put("mimeType", med.media().mimeType());
                m.put("durationSec", med.media().durationSec());
                m.put("caption", med.caption());
            }
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private ReplyPart decodePart(Map<String, Object> m) {
        String kind = (String) m.get("kind");
        return switch (kind) {
            case "text" -> new ReplyPart.Text((String) m.get("text"));
            case "buttons" -> new ReplyPart.Buttons(
                    (String) m.get("text"),
                    ((List<Map<String, Object>>) m.get("buttons")).stream()
                            .map(b -> new ReplyPart.Button((String) b.get("id"), (String) b.get("label"))).toList());
            case "list_menu" -> new ReplyPart.ListMenu(
                    (String) m.get("text"),
                    ((List<Map<String, Object>>) m.get("sections")).stream().map(s -> new ReplyPart.Section(
                            (String) s.get("title"),
                            ((List<Map<String, Object>>) s.get("items")).stream()
                                    .map(i -> new ReplyPart.SectionItem(
                                            (String) i.get("id"), (String) i.get("title"), (String) i.get("description")))
                                    .toList()
                    )).toList());
            case "template" -> new ReplyPart.Template(
                    (String) m.get("name"), (String) m.get("language"), (List<String>) m.get("params"));
            case "media" -> {
                String mediaUrl = (String) m.get("mediaUrl");
                String mediaData = (String) m.get("mediaData");
                yield new ReplyPart.Media(new MediaRef(
                        mediaUrl == null ? null : URI.create(mediaUrl),
                        mediaData == null ? null : Base64.getDecoder().decode(mediaData),
                        (String) m.get("mimeType"),
                        (Integer) m.get("durationSec"),
                        null
                ), (String) m.get("caption"));
            }
            default -> throw new IllegalArgumentException("ReplyPart desconhecido: " + kind);
        };
    }

    private Map<String, Object> encodeHandoff(HandoffDecision handoff) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("reason", handoff.reason().name());
        m.put("summary", handoff.summary());
        m.put("department", handoff.department());
        return m;
    }

    private HandoffDecision decodeHandoff(Map<String, Object> m) {
        return new HandoffDecision(
                HandoffReason.valueOf((String) m.get("reason")), (String) m.get("summary"), (String) m.get("department"));
    }

    private Map<String, Object> encodeEvent(DomainEvent event) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", event.id().toString());
        m.put("type", event.type());
        m.put("occurredAt", event.occurredAt().toString());
        m.put("botId", event.botId().value());
        m.put("conversationId", event.conversationId().value().toString());
        m.put("payload", event.payload());
        return m;
    }

    @SuppressWarnings("unchecked")
    private DomainEvent decodeEvent(Map<String, Object> m) {
        Map<String, Object> payload = (Map<String, Object>) m.get("payload");
        return new DomainEvent(
                UUID.fromString((String) m.get("id")),
                (String) m.get("type"),
                Instant.parse((String) m.get("occurredAt")),
                new BotId((String) m.get("botId")),
                new ConversationId(UUID.fromString((String) m.get("conversationId"))),
                payload == null ? Map.of() : new LinkedHashMap<>(payload));
    }
}
