package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Entrada do Dispatcher: a resposta ja aprovada pelos Guardrails, a decisao
 * de transbordo (se houver) e o que ele precisa para persistir e notificar
 * (ARCHITECTURE.md secao 6.7).
 */
public record DispatchRequest(
        BotId botId,
        SourceRef source,
        String messageId,
        Conversation conversation,
        ContactRef contact,
        List<String> recentMessages,
        List<ReplyPart> messages,
        @Nullable HandoffDecision handoff,
        List<DomainEvent> additionalEvents
) {

    public DispatchRequest {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(contact, "contact");
        recentMessages = List.copyOf(recentMessages);
        messages = List.copyOf(messages);
        additionalEvents = List.copyOf(additionalEvents);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private BotId botId;
        private SourceRef source;
        private String messageId;
        private Conversation conversation;
        private ContactRef contact;
        private List<String> recentMessages = List.of();
        private List<ReplyPart> messages = List.of();
        private @Nullable HandoffDecision handoff;
        private List<DomainEvent> additionalEvents = List.of();

        public Builder botId(BotId botId) {
            this.botId = botId;
            return this;
        }

        public Builder source(SourceRef source) {
            this.source = source;
            return this;
        }

        public Builder messageId(String messageId) {
            this.messageId = messageId;
            return this;
        }

        public Builder conversation(Conversation conversation) {
            this.conversation = conversation;
            return this;
        }

        public Builder contact(ContactRef contact) {
            this.contact = contact;
            return this;
        }

        public Builder recentMessages(List<String> recentMessages) {
            this.recentMessages = recentMessages;
            return this;
        }

        public Builder messages(List<ReplyPart> messages) {
            this.messages = messages;
            return this;
        }

        public Builder handoff(@Nullable HandoffDecision handoff) {
            this.handoff = handoff;
            return this;
        }

        public Builder additionalEvents(List<DomainEvent> additionalEvents) {
            this.additionalEvents = additionalEvents;
            return this;
        }

        public DispatchRequest build() {
            return new DispatchRequest(botId, source, messageId, conversation, contact, recentMessages, messages, handoff, additionalEvents);
        }
    }
}
