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
 * Devolve uma conversa em transbordo para o bot (ARCHITECTURE.md secao 11):
 * {@code HANDOFF_PENDING}/{@code HUMAN_ACTIVE} -&gt; {@code BOT_ACTIVE}, com
 * emissao de {@code handoff.released}. Usado tanto pela liberacao manual
 * (atendente, via API - docs/IMPLEMENTATION_CHECKLIST.md secao 14) quanto
 * pelo job agendado por {@link HandoffTimeout}. Idempotente: se a conversa
 * ja nao estiver em nenhum desses dois estados (ja liberada, ou fechada),
 * nao faz nada - dispensa qualquer cancelamento do job de timeout quando um
 * atendente libera a conversa antes dele disparar.
 */
public final class ReleaseHandoff {

    private final ConversationStore store;
    private final EventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    public ReleaseHandoff(ConversationStore store, EventPublisher events, TransactionRunner tx, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.events = Objects.requireNonNull(events, "events");
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Optional<Conversation> release(ConversationId conversationId, String reason) {
        Objects.requireNonNull(conversationId, "conversationId");
        Objects.requireNonNull(reason, "reason");

        return tx.inTransaction(() -> {
            Optional<Conversation> found = store.findConversationById(conversationId);
            if (found.isEmpty()) {
                return Optional.<Conversation>empty();
            }

            Conversation conversation = found.get();
            if (conversation.state() != ConversationState.HANDOFF_PENDING
                    && conversation.state() != ConversationState.HUMAN_ACTIVE) {
                return Optional.of(conversation);
            }

            Conversation released = store.save(conversation.withState(ConversationState.BOT_ACTIVE));
            events.publish(List.of(new DomainEvent(UUID.randomUUID(), "handoff.released", clock.instant(),
                    released.botId(), released.id(), Map.of("reason", reason))));
            return Optional.of(released);
        });
    }
}
