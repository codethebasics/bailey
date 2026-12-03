package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Snapshot somente leitura de tudo que o core guarda sobre um contato
 * (ARCHITECTURE.md seção 16, LGPD: "endpoints/rotinas de exportação e
 * exclusão de dados por contato", M5).
 */
public record ContactDataExport(Contact contact, List<ConversationExport> conversations) {

    public ContactDataExport {
        Objects.requireNonNull(contact, "contact");
        conversations = List.copyOf(conversations);
    }

    public record ConversationExport(ConversationId conversationId, ConversationState state, List<StoredMessage> messages) {

        public ConversationExport {
            Objects.requireNonNull(conversationId, "conversationId");
            Objects.requireNonNull(state, "state");
            messages = List.copyOf(messages);
        }
    }

    /** direction: "inbound"/"outbound", espelhando a coluna de mesmo nome em `messages` - sem um enum novo de core só pra isto. */
    public record StoredMessage(
            String direction, MessageType type, @Nullable String content, @Nullable String mediaUrl, Instant createdAt
    ) {

        public StoredMessage {
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }
}
