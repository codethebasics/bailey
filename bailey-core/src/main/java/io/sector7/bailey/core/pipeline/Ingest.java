package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.port.ConversationStore;

import java.util.Objects;
import java.util.Optional;

/**
 * Primeiro passo do pipeline (ARCHITECTURE.md secao 6.1): verifica idempotencia,
 * resolve/cria Contact e Conversation, persiste a mensagem com traceId.
 */
public final class Ingest {

    private final ConversationStore store;

    public Ingest(ConversationStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    public IngestResult ingest(InboundMessage message, String traceId) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(traceId, "traceId");

        Optional<OutboundReply> existing = store.findIdempotentReply(message.botId(), message.source(), message.id());
        if (existing.isPresent()) {
            return new IngestResult.Duplicate(existing.get());
        }

        Contact contact = store.findOrCreateContact(message.botId(), message.contact());
        Conversation conversation = store.findOrCreateConversation(message.botId(), contact, message.source());
        store.appendMessage(conversation.id(), message, traceId);

        return new IngestResult.Accepted(conversation, contact);
    }
}
