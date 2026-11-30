package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.ValidationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * POST /v1/messages (ARCHITECTURE.md secao 9). Escopo M1: so reply_mode
 * "sync" - "callback" e "channel" respondem 501, nao sao mal-interpretados
 * em silencio (callback depende de JobScheduler, channel de um ChannelPort
 * de push; nenhum dos dois existe em M1).
 */
@RestController
@RequestMapping("/v1/messages")
public class MessagesController {

    private final ChannelPort httpChannelPort;
    private final HandleInboundMessage handleInboundMessage;
    private final BotConfig botConfig;

    public MessagesController(ChannelPort httpChannelPort, HandleInboundMessage handleInboundMessage, BotConfig botConfig) {
        this.httpChannelPort = Objects.requireNonNull(httpChannelPort, "httpChannelPort");
        this.handleInboundMessage = Objects.requireNonNull(handleInboundMessage, "handleInboundMessage");
        this.botConfig = Objects.requireNonNull(botConfig, "botConfig");
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> receive(HttpServletRequest request) {
        RawRequest rawRequest = new RawRequest(headersOf(request), bodyOf(request));

        InboundMessage message = httpChannelPort.parseWebhook(rawRequest).get(0);
        String replyMode = String.valueOf(message.metadata().getOrDefault("reply_mode", "sync"));

        if (!"sync".equals(replyMode)) {
            return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                    .body(Map.of("detail", "reply_mode '" + replyMode + "' ainda nao implementado (so 'sync' no marco M1)"));
        }

        String traceId = UUID.randomUUID().toString();
        Optional<OutboundReply> reply = handleInboundMessage.handle(message, traceId, botConfig);

        return ResponseEntity.ok(toResponseBody(reply));
    }

    @ExceptionHandler(ValidationException.class)
    public ProblemDetail handleValidationException(ValidationException e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Requisicao invalida");
        problem.setDetail(e.getMessage());
        return problem;
    }

    private static Map<String, Object> toResponseBody(Optional<OutboundReply> reply) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (reply.isEmpty()) {
            body.put("conversation_id", null);
            body.put("messages", List.of());
            body.put("handoff", null);
            body.put("events", List.of());
            return body;
        }

        OutboundReply outboundReply = reply.get();
        body.put("conversation_id", outboundReply.conversationId().value().toString());
        body.put("messages", outboundReply.messages().stream().map(MessagesController::toJson).toList());
        body.put("handoff", outboundReply.handoff() == null ? null : toJson(outboundReply.handoff()));
        body.put("events", outboundReply.events().stream().map(MessagesController::toJson).toList());
        return body;
    }

    private static Map<String, Object> toJson(ReplyPart part) {
        Map<String, Object> json = new LinkedHashMap<>();
        switch (part) {
            case ReplyPart.Text t -> {
                json.put("type", "text");
                json.put("text", t.text());
            }
            case ReplyPart.Buttons b -> {
                json.put("type", "buttons");
                json.put("text", b.text());
                json.put("buttons", b.buttons().stream()
                        .map(btn -> Map.of("id", btn.id(), "label", btn.label())).toList());
            }
            case ReplyPart.ListMenu l -> {
                json.put("type", "list");
                json.put("text", l.text());
            }
            case ReplyPart.Template t -> {
                json.put("type", "template");
                json.put("name", t.name());
                json.put("language", t.language());
                json.put("params", t.params());
            }
            case ReplyPart.Media m -> {
                json.put("type", "media");
                json.put("caption", m.caption());
                json.put("media_url", mediaUrlOf(m.media()));
            }
        }
        return json;
    }

    private static String mediaUrlOf(MediaRef media) {
        return media.url() == null ? null : media.url().toString();
    }

    private static Map<String, Object> toJson(HandoffDecision handoff) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("reason", handoff.reason().name());
        json.put("summary", handoff.summary());
        json.put("department", handoff.department());
        return json;
    }

    private static Map<String, Object> toJson(DomainEvent event) {
        return Map.of("type", event.type());
    }

    private static byte[] bodyOf(HttpServletRequest request) {
        try {
            return request.getInputStream().readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao ler o corpo da requisicao", e);
        }
    }

    private static Map<String, String> headersOf(HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        if (names == null) {
            return Collections.emptyMap();
        }
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            headers.put(name, request.getHeader(name));
        }
        return headers;
    }
}
