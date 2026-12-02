package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.TransactionRunner;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.time.Duration;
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
    private final @Nullable HandoffTimeout handoffTimeout;
    private final @Nullable Duration handoffTimeoutDuration;

    public Dispatcher(ConversationStore store, HandoffPort handoffPort, EventPublisher events,
                       TransactionRunner tx, Clock clock) {
        this(store, handoffPort, events, tx, clock, null, null);
    }

    /**
     * @param handoffTimeout agenda a liberacao automatica do transbordo
     *                        (ARCHITECTURE.md secao 11) via {@link HandoffTimeout}; {@code null}
     *                        enquanto a infraestrutura real do Scheduler para esse job nao
     *                        existir (docs/IMPLEMENTATION_CHECKLIST.md secao 11/14) - mesmo
     *                        padrao adotado para o {@link Buffer} em feature/pipeline-buffer.
     * @param handoffTimeoutDuration janela do timeout; {@code null} junto com {@code handoffTimeout == null}.
     */
    public Dispatcher(ConversationStore store, HandoffPort handoffPort, EventPublisher events,
                       TransactionRunner tx, Clock clock, @Nullable HandoffTimeout handoffTimeout,
                       @Nullable Duration handoffTimeoutDuration) {
        this.store = Objects.requireNonNull(store, "store");
        this.handoffPort = Objects.requireNonNull(handoffPort, "handoffPort");
        this.events = Objects.requireNonNull(events, "events");
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.handoffTimeout = handoffTimeout;
        this.handoffTimeoutDuration = handoffTimeoutDuration;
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
                HandoffTicket ticket = handoffPort.open(snapshot, handoff);
                store.saveHandoffTicket(conversation.id(), ticket);
                emitted.add(domainEvent("handoff.requested", conversation,
                        Map.of("reason", handoff.reason().name(), "summary", handoff.summary())));
                if (handoffTimeout != null && handoffTimeoutDuration != null) {
                    handoffTimeout.schedule(conversation, clock.instant(), handoffTimeoutDuration);
                }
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

    /**
     * Encaminha uma mensagem do usuario para quem assumiu o transbordo, em
     * vez de responder (chamado por {@link HandleInboundMessage} quando as
     * Politicas bloqueiam silenciosamente por HANDOFF_PENDING/HUMAN_ACTIVE -
     * feature/pipeline-forward-to-handoff). Sem transacao: so leitura +
     * uma chamada externa, nao ha escrita no banco para manter atomica.
     * No-op se a conversa nao tiver um ticket aberto (handoff ja liberado,
     * ou adapter que nao persiste - LoggingHandoffPort).
     */
    public void forwardToHandoff(Conversation conversation, InboundMessage message) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(message, "message");
        store.findHandoffTicket(conversation.id()).ifPresent(ticket -> handoffPort.forwardUserMessage(ticket, message));
    }

    private DomainEvent domainEvent(String type, Conversation conversation, Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID(), type, clock.instant(), conversation.botId(), conversation.id(), payload);
    }
}
