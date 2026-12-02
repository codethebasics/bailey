package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.TransactionRunner;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Ultimo passo do pipeline (ARCHITECTURE.md secao 6.7): persiste a resposta
 * (para idempotencia), executa o transbordo quando decidido, e grava os
 * eventos no outbox na mesma transacao (AGENTS.md regra 7).
 *
 * <p>Escopo atual (M1 - modo cerebro): nao envia pelo ChannelPort. O envio
 * por canal (WhatsApp) e responsabilidade de quem compoe a aplicacao a
 * partir de M2 - ver docs/IMPLEMENTATION_CHECKLIST.md.
 */
public final class Dispatcher {

    private final ConversationStore store;
    private final HandoffPort handoffPort;
    private final EventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    public Dispatcher(ConversationStore store, HandoffPort handoffPort, EventPublisher events,
                       TransactionRunner tx, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.handoffPort = Objects.requireNonNull(handoffPort, "handoffPort");
        this.events = Objects.requireNonNull(events, "events");
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public OutboundReply dispatch(DispatchRequest request) {
        Objects.requireNonNull(request, "request");

        return tx.inTransaction(() -> {
            List<DomainEvent> emitted = new ArrayList<>();
            Conversation conversation = request.conversation();
            HandoffDecision handoff = request.handoff();

            if (handoff != null) {
                conversation = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
                ConversationSnapshot snapshot = new ConversationSnapshot(
                        conversation.id(), conversation.botId(), request.contact(), request.recentMessages());
                handoffPort.open(snapshot, handoff);
                emitted.add(domainEvent("handoff.requested", conversation,
                        Map.of("reason", handoff.reason().name(), "summary", handoff.summary())));
            }

            emitted.add(domainEvent("reply.generated", conversation, Map.of("message_count", request.messages().size())));
            emitted.addAll(request.additionalEvents());

            OutboundReply reply = new OutboundReply(conversation.id(), request.messages(), handoff, emitted);

            store.recordIdempotentReply(request.botId(), request.source(), request.messageId(), reply);
            // corta o que findPendingInboundMessages considera pendente - feature/pipeline-buffer-scheduler-real.
            store.markOutboundSent(conversation.id());
            events.publish(emitted);

            return reply;
        });
    }

    private DomainEvent domainEvent(String type, Conversation conversation, Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID(), type, clock.instant(), conversation.botId(), conversation.id(), payload);
    }
}
