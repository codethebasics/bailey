package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.SourceRef;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CloseConversationTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final InMemoryEventPublisher events = new InMemoryEventPublisher();
    private final CountingTransactionRunner tx = new CountingTransactionRunner();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
    private final CloseConversation closeConversation = new CloseConversation(store, events, tx, clock);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    private Conversation newConversationIn(ConversationState state) {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        if (state == ConversationState.BOT_ACTIVE) {
            return conversation;
        }
        if (state == ConversationState.HUMAN_ACTIVE) {
            conversation = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
        }
        return store.save(conversation.withState(state));
    }

    @Test
    void closesAConversationInBotActive() {
        Conversation conversation = newConversationIn(ConversationState.BOT_ACTIVE);

        Optional<Conversation> closed = closeConversation.close(conversation.id(), "atendimento concluido");

        assertThat(closed).hasValueSatisfying(c -> assertThat(c.state()).isEqualTo(ConversationState.CLOSED));
        assertThat(store.findConversationById(conversation.id())).hasValueSatisfying(
                c -> assertThat(c.state()).isEqualTo(ConversationState.CLOSED));
    }

    @Test
    void closesAConversationInHumanActive() {
        Conversation conversation = newConversationIn(ConversationState.HUMAN_ACTIVE);

        Optional<Conversation> closed = closeConversation.close(conversation.id(), "atendente encerrou");

        assertThat(closed).hasValueSatisfying(c -> assertThat(c.state()).isEqualTo(ConversationState.CLOSED));
    }

    @Test
    void emitsConversationClosedWithTheGivenReasonAndTheClockInstant() {
        Conversation conversation = newConversationIn(ConversationState.BOT_ACTIVE);

        closeConversation.close(conversation.id(), "atendimento concluido");

        assertThat(events.publishedEvents()).hasSize(1);
        assertThat(events.publishedEvents().get(0).type()).isEqualTo("conversation.closed");
        assertThat(events.publishedEvents().get(0).occurredAt()).isEqualTo(clock.instant());
        assertThat(events.publishedEvents().get(0).payload()).containsEntry("reason", "atendimento concluido");
    }

    @Test
    void isANoOpWhenAlreadyClosed() {
        Conversation conversation = newConversationIn(ConversationState.CLOSED);

        Optional<Conversation> closed = closeConversation.close(conversation.id(), "atendimento concluido");

        assertThat(closed).hasValueSatisfying(c -> assertThat(c.state()).isEqualTo(ConversationState.CLOSED));
        assertThat(events.publishedEvents()).isEmpty();
    }

    @Test
    void rejectsClosingAConversationStillInHandoffPending() {
        Conversation conversation = newConversationIn(ConversationState.HANDOFF_PENDING);

        assertThatThrownBy(() -> closeConversation.close(conversation.id(), "atendimento concluido"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(events.publishedEvents()).isEmpty();
    }

    @Test
    void returnsEmptyWhenTheConversationDoesNotExist() {
        Optional<Conversation> closed = closeConversation.close(ConversationId.newId(), "atendimento concluido");

        assertThat(closed).isEmpty();
        assertThat(events.publishedEvents()).isEmpty();
    }

    @Test
    void runsInsideTheTransactionRunner() {
        Conversation conversation = newConversationIn(ConversationState.BOT_ACTIVE);

        closeConversation.close(conversation.id(), "atendimento concluido");

        assertThat(tx.invocations()).isEqualTo(1);
    }
}
