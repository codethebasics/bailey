package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;
import io.sector7.bailey.testsupport.FakeConversationStore;
import io.sector7.bailey.testsupport.FakeEventPublisher;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class ReleaseHandoffTimeoutHandlerTest {

    private final FakeConversationStore store = new FakeConversationStore();
    private final FakeEventPublisher events = new FakeEventPublisher();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
    private final ReleaseHandoff releaseHandoff = new ReleaseHandoff(store, events, new io.sector7.bailey.core.port.TransactionRunner() {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return work.get();
        }
    }, clock);
    private final ReleaseHandoffTimeoutHandler handler = new ReleaseHandoffTimeoutHandler(releaseHandoff);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("fake-push", "acc-1", null);
    private final ContactRef contactRef = new ContactRef("5561999990000", "5561999990000", "Ana");

    @Test
    void releasesAConversationStillInHandoffPendingBackToBotActive() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        handler.handle(Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value()));

        assertThat(store.findConversationById(conversation.id())).hasValueSatisfying(
                c -> assertThat(c.state()).isEqualTo(ConversationState.BOT_ACTIVE));
        assertThat(events.publishedEvents()).extracting(e -> e.type()).contains("handoff.released");
    }

    @Test
    void releasesAConversationWhereAnAttendantAlreadyTookOver() {
        // atendente ja assumiu (HUMAN_ACTIVE) antes do timeout disparar - ainda e
        // uma transicao valida pro ReleaseHandoff executar (volta pro bot de
        // qualquer forma); o no-op real e testado a seguir, quando a conversa ja
        // nao esta em nenhum dos dois estados de origem.
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        Conversation pending = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
        store.save(pending.withState(ConversationState.HUMAN_ACTIVE));

        handler.handle(Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value()));

        assertThat(store.findConversationById(conversation.id())).hasValueSatisfying(
                c -> assertThat(c.state()).isEqualTo(ConversationState.BOT_ACTIVE));
    }

    @Test
    void isANoOpWhenTheHandoffWasAlreadyReleasedBeforeTheTimeoutFired() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
        releaseHandoff.release(conversation.id(), "manual");
        int eventsBeforeTimeout = events.publishedEvents().size();

        handler.handle(Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value()));

        assertThat(events.publishedEvents()).hasSize(eventsBeforeTimeout);
    }
}
