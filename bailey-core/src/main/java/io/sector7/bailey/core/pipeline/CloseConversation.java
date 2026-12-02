package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import io.sector7.bailey.core.port.TransactionRunner;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Encerra uma conversa (ARCHITECTURE.md secao 11), emitindo
 * {@code conversation.closed}. Idempotente so para o caso trivial (ja
 * fechada - nao reemite o evento); fora isso, a validade da transicao e
 * de {@link Conversation#withState} - uma conversa em {@code HANDOFF_PENDING}
 * nao pode ser fechada direto (tem que passar por {@code HUMAN_ACTIVE} ou
 * voltar a {@code BOT_ACTIVE} primeiro), e isso deve ser um erro visivel
 * para quem chamou (ex.: API - docs/IMPLEMENTATION_CHECKLIST.md secao 14),
 * nao um no-op silencioso.
 */
public final class CloseConversation {

    private final ConversationStore store;
    private final EventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    public CloseConversation(ConversationStore store, EventPublisher events, TransactionRunner tx, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.events = Objects.requireNonNull(events, "events");
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Optional<Conversation> close(ConversationId conversationId, String reason) {
        Objects.requireNonNull(conversationId, "conversationId");
        Objects.requireNonNull(reason, "reason");

        return tx.inTransaction(() -> {
            Optional<Conversation> found = store.findConversationById(conversationId);
            if (found.isEmpty()) {
                return Optional.<Conversation>empty();
            }

            Conversation conversation = found.get();
            if (conversation.state() == ConversationState.CLOSED) {
                return Optional.of(conversation);
            }

            Conversation closed = store.save(conversation.withState(ConversationState.CLOSED));
            events.publish(List.of(new DomainEvent(UUID.randomUUID(), "conversation.closed", clock.instant(),
                    closed.botId(), closed.id(), Map.of("reason", reason))));
            return Optional.of(closed);
        });
    }
}
