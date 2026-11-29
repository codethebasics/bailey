package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Transicoes de estado passam por {@link #withState}, que rejeita transicoes
 * invalidas (ARCHITECTURE.md secao 11). O versionamento otimista (coluna
 * {@code version}) e responsabilidade de quem persiste (ConversationStore);
 * o valor aqui apenas acompanha o que foi lido.
 */
public record Conversation(
        ConversationId id,
        BotId botId,
        ContactId contactId,
        ConversationState state,
        long version,
        @Nullable String summary,
        @Nullable String assignedDepartment
) {

    public Conversation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(contactId, "contactId");
        Objects.requireNonNull(state, "state");
    }

    public Conversation withState(ConversationState next) {
        if (!state.canTransitionTo(next)) {
            throw new IllegalStateException("Transicao invalida: " + state + " -> " + next);
        }
        return new Conversation(id, botId, contactId, next, version, summary, assignedDepartment);
    }
}
