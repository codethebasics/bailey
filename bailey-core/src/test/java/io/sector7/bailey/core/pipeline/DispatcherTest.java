package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.HandoffTicket;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DispatcherTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final InMemoryHandoffPort handoffPort = new InMemoryHandoffPort();
    private final InMemoryEventPublisher events = new InMemoryEventPublisher();
    private final CountingTransactionRunner tx = new CountingTransactionRunner();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    private final Dispatcher dispatcher = new Dispatcher(store, handoffPort, events, tx, clock);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    private Conversation newConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        return store.findOrCreateConversation(botId, contact, source);
    }

    private DispatchRequest.Builder baseRequest(Conversation conversation) {
        return DispatchRequest.builder()
                .botId(botId)
                .source(source)
                .messageId("msg-1")
                .conversation(conversation)
                .contact(contactRef)
                .recentMessages(List.of())
                .messages(List.of(new ReplyPart.Text("Atendemos sim!")));
    }

    @Test
    void dispatchWithoutHandoffPersistsIdempotentReplyAndKeepsConversationActive() {
        Conversation conversation = newConversation();

        OutboundReply reply = dispatcher.dispatch(baseRequest(conversation).build());

        assertThat(reply.messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
        assertThat(reply.handoff()).isNull();
        assertThat(store.findIdempotentReply(botId, source, "msg-1")).contains(reply);
        assertThat(store.findConversationById(conversation.id())).hasValueSatisfying(
                c -> assertThat(c.state()).isEqualTo(ConversationState.BOT_ACTIVE));
        assertThat(handoffPort.openedTickets()).isEmpty();
    }

    @Test
    void dispatchWithoutHandoffEmitsOnlyReplyGeneratedEvent() {
        Conversation conversation = newConversation();

        dispatcher.dispatch(baseRequest(conversation).build());

        assertThat(events.publishedEvents()).extracting(e -> e.type()).containsExactly("reply.generated");
    }

    @Test
    void dispatchWithHandoffTransitionsConversationAndOpensTicket() {
        Conversation conversation = newConversation();
        HandoffDecision handoff = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");

        OutboundReply reply = dispatcher.dispatch(baseRequest(conversation).handoff(handoff).build());

        assertThat(reply.handoff()).isEqualTo(handoff);
        assertThat(store.findConversationById(conversation.id())).hasValueSatisfying(
                c -> assertThat(c.state()).isEqualTo(ConversationState.HANDOFF_PENDING));
        assertThat(handoffPort.openedTickets()).hasSize(1);
        assertThat(handoffPort.openedTickets().get(0).department()).isEqualTo("vendas");
    }

    @Test
    void dispatchWithHandoffPersistsTheTicketForLaterForwarding() {
        Conversation conversation = newConversation();
        HandoffDecision handoff = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");

        dispatcher.dispatch(baseRequest(conversation).handoff(handoff).build());

        HandoffTicket openedTicket = handoffPort.openedTickets().get(0);
        assertThat(store.findHandoffTicket(conversation.id())).contains(openedTicket);
    }

    @Test
    void forwardToHandoffDelegatesToHandoffPortWhenATicketExists() {
        Conversation conversation = newConversation();
        HandoffDecision handoff = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);
        dispatcher.dispatch(baseRequest(conversation).handoff(handoff).build());
        HandoffTicket ticket = handoffPort.openedTickets().get(0);
        InboundMessage message = new InboundMessage("msg-2", botId, source, contactRef, null,
                MessageType.TEXT, "ainda aqui", null, clock.instant(), Map.of());

        dispatcher.forwardToHandoff(store.findConversationById(conversation.id()).orElseThrow(), message);

        assertThat(handoffPort.forwardedMessages(ticket)).containsExactly(message);
    }

    @Test
    void forwardToHandoffIsANoOpWhenNoTicketWasEverOpened() {
        Conversation conversation = newConversation();
        InboundMessage message = new InboundMessage("msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, clock.instant(), Map.of());

        dispatcher.forwardToHandoff(conversation, message);

        assertThat(handoffPort.openedTickets()).isEmpty();
    }

    @Test
    void dispatchWithHandoffEmitsBothEvents() {
        Conversation conversation = newConversation();
        HandoffDecision handoff = new HandoffDecision(HandoffReason.KB_MISS, "sem evidencia", null);

        dispatcher.dispatch(baseRequest(conversation).handoff(handoff).build());

        assertThat(events.publishedEvents()).extracting(e -> e.type())
                .containsExactlyInAnyOrder("reply.generated", "handoff.requested");
    }

    @Test
    void dispatchRunsInsideTheTransactionRunnerExactlyOnce() {
        Conversation conversation = newConversation();

        dispatcher.dispatch(baseRequest(conversation).build());

        assertThat(tx.invocations()).isEqualTo(1);
    }

    @Test
    void additionalEventsAreEmittedAndPublishedAlongsideTheStandardOnes() {
        Conversation conversation = newConversation();
        DomainEvent kbMiss = new DomainEvent(UUID.randomUUID(), "kb.miss", clock.instant(), botId, conversation.id(), Map.of());

        OutboundReply reply = dispatcher.dispatch(baseRequest(conversation).additionalEvents(List.of(kbMiss)).build());

        assertThat(reply.events()).contains(kbMiss);
        assertThat(events.publishedEvents()).contains(kbMiss);
        assertThat(events.publishedEvents()).extracting(e -> e.type())
                .containsExactlyInAnyOrder("reply.generated", "kb.miss");
    }

    @Test
    void eventsCarryTheOccurredAtFromTheInjectedClock() {
        Conversation conversation = newConversation();

        dispatcher.dispatch(baseRequest(conversation).build());

        assertThat(events.publishedEvents()).allSatisfy(
                e -> assertThat(e.occurredAt()).isEqualTo(Instant.parse("2026-11-30T12:00:00Z")));
    }

    @Test
    void dispatchMarksOutboundSentSoPendingInboundMessagesAreCutOffAfterThisPoint() {
        Conversation conversation = newConversation();
        store.appendMessage(conversation.id(), new io.sector7.bailey.core.domain.InboundMessage(
                "msg-before", botId, source, contactRef, null, io.sector7.bailey.core.domain.MessageType.TEXT,
                "oi", null, Instant.parse("2026-11-30T11:00:00Z"), Map.of()), "trace-1");

        dispatcher.dispatch(baseRequest(conversation).build());

        assertThat(store.findPendingInboundMessages(conversation.id())).isEmpty();
    }

    @Test
    void dispatchWithHandoffSchedulesTheAutoReleaseTimeoutWhenConfigured() {
        InMemoryJobScheduler jobScheduler = new InMemoryJobScheduler();
        Dispatcher dispatcherWithTimeout = new Dispatcher(store, handoffPort, events, tx, clock,
                new HandoffTimeout(jobScheduler), Duration.ofMinutes(30));
        Conversation conversation = newConversation();
        HandoffDecision handoff = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);

        dispatcherWithTimeout.dispatch(baseRequest(conversation).handoff(handoff).build());

        var job = jobScheduler.scheduledJobs().get(HandoffTimeout.jobId(conversation.id()));
        assertThat(job).isNotNull();
        assertThat(job.jobType()).isEqualTo(HandoffTimeout.JOB_TYPE);
        assertThat(job.runAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(30)));
    }

    @Test
    void dispatchWithoutHandoffNeverSchedulesATimeoutEvenWhenConfigured() {
        InMemoryJobScheduler jobScheduler = new InMemoryJobScheduler();
        Dispatcher dispatcherWithTimeout = new Dispatcher(store, handoffPort, events, tx, clock,
                new HandoffTimeout(jobScheduler), Duration.ofMinutes(30));
        Conversation conversation = newConversation();

        dispatcherWithTimeout.dispatch(baseRequest(conversation).build());

        assertThat(jobScheduler.scheduledJobs()).isEmpty();
    }
}
