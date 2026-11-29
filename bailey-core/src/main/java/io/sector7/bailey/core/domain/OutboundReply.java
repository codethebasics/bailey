package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Resposta produzida pelo nucleo para uma conversa.
 */
public record OutboundReply(
        ConversationId conversationId,
        List<ReplyPart> messages,
        @Nullable HandoffDecision handoff,
        List<DomainEvent> events
) {

    public OutboundReply {
        Objects.requireNonNull(conversationId, "conversationId");
        messages = List.copyOf(messages);
        events = List.copyOf(events);
    }
}
