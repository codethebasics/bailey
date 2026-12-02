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

    /**
     * Em HUMAN_ACTIVE o bot nunca responde (AGENTS.md regra 9). Em
     * HANDOFF_PENDING tambem nao - um atendente ainda nao assumiu, mas o
     * pedido de transbordo ja foi feito; o bot continuar respondendo
     * normalmente conflitaria com isso (o usuario pediu um humano, nao
     * mais conversa com o bot). Mensagens recebidas nesses dois estados
     * sao roteadas para quem assumiu o transbordo em vez de respondidas -
     * feature/pipeline-forward-to-handoff.
     */
    public boolean botMayRespond() {
        return this == BOT_ACTIVE || this == CLOSED;
    }
}
