package io.sector7.bailey.core.domain;

import java.util.Set;

/**
 * Estados da conversa (ARCHITECTURE.md secao 11). Transicoes validas:
 * BOT_ACTIVE -> HANDOFF_PENDING, CLOSED
 * HANDOFF_PENDING -> HUMAN_ACTIVE, BOT_ACTIVE
 * HUMAN_ACTIVE -> BOT_ACTIVE, CLOSED
 * CLOSED -> BOT_ACTIVE
 */
public enum ConversationState {

    BOT_ACTIVE {
        @Override
        Set<ConversationState> allowedNextStates() {
            return Set.of(HANDOFF_PENDING, CLOSED);
        }
    },
    HANDOFF_PENDING {
        @Override
        Set<ConversationState> allowedNextStates() {
            return Set.of(HUMAN_ACTIVE, BOT_ACTIVE);
        }
    },
    HUMAN_ACTIVE {
        @Override
        Set<ConversationState> allowedNextStates() {
            return Set.of(BOT_ACTIVE, CLOSED);
        }
    },
    CLOSED {
        @Override
        Set<ConversationState> allowedNextStates() {
            return Set.of(BOT_ACTIVE);
        }
    };

    abstract Set<ConversationState> allowedNextStates();

    boolean canTransitionTo(ConversationState next) {
        return allowedNextStates().contains(next);
    }

    /** Em HUMAN_ACTIVE o bot nunca responde (AGENTS.md regra 9). */
    public boolean botMayRespond() {
        return this != HUMAN_ACTIVE;
    }
}
