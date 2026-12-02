package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationTest {

    private final ConversationId id = ConversationId.newId();
    private final BotId botId = new BotId("clinica-sorriso");
    private final ContactId contactId = new ContactId("5561999990000");

    private Conversation newConversation(ConversationState state) {
        return new Conversation(id, botId, contactId, state, 0L, null, null);
    }

    @Test
    void botActiveCanTransitionToHandoffPending() {
        Conversation conversation = newConversation(ConversationState.BOT_ACTIVE);

        Conversation next = conversation.withState(ConversationState.HANDOFF_PENDING);

        assertThat(next.state()).isEqualTo(ConversationState.HANDOFF_PENDING);
    }

    @Test
    void botActiveCanTransitionToClosed() {
        Conversation conversation = newConversation(ConversationState.BOT_ACTIVE);

        assertThat(conversation.withState(ConversationState.CLOSED).state()).isEqualTo(ConversationState.CLOSED);
    }

    @Test
    void handoffPendingCanTransitionToHumanActiveOrBackToBotActive() {
        Conversation pending = newConversation(ConversationState.HANDOFF_PENDING);

        assertThat(pending.withState(ConversationState.HUMAN_ACTIVE).state())
                .isEqualTo(ConversationState.HUMAN_ACTIVE);
        assertThat(pending.withState(ConversationState.BOT_ACTIVE).state())
                .isEqualTo(ConversationState.BOT_ACTIVE);
    }

    @Test
    void humanActiveCanTransitionToBotActiveOrClosed() {
        Conversation active = newConversation(ConversationState.HUMAN_ACTIVE);

        assertThat(active.withState(ConversationState.BOT_ACTIVE).state()).isEqualTo(ConversationState.BOT_ACTIVE);
        assertThat(active.withState(ConversationState.CLOSED).state()).isEqualTo(ConversationState.CLOSED);
    }

    @Test
    void closedCanTransitionBackToBotActiveOnNewContactMessage() {
        Conversation closed = newConversation(ConversationState.CLOSED);

        assertThat(closed.withState(ConversationState.BOT_ACTIVE).state()).isEqualTo(ConversationState.BOT_ACTIVE);
    }

    @Test
    void rejectsInvalidTransitions() {
        Conversation botActive = newConversation(ConversationState.BOT_ACTIVE);
        assertThatThrownBy(() -> botActive.withState(ConversationState.HUMAN_ACTIVE))
                .isInstanceOf(IllegalStateException.class);

        Conversation closed = newConversation(ConversationState.CLOSED);
        assertThatThrownBy(() -> closed.withState(ConversationState.HANDOFF_PENDING))
                .isInstanceOf(IllegalStateException.class);

        Conversation handoffPending = newConversation(ConversationState.HANDOFF_PENDING);
        assertThatThrownBy(() -> handoffPending.withState(ConversationState.CLOSED))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTransitionToSameState() {
        Conversation botActive = newConversation(ConversationState.BOT_ACTIVE);

        assertThatThrownBy(() -> botActive.withState(ConversationState.BOT_ACTIVE))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void humanActiveNeverResponds() {
        Conversation active = newConversation(ConversationState.HUMAN_ACTIVE);

        assertThat(active.state().botMayRespond()).isFalse();
    }

    @Test
    void botActiveAllowsBotToRespond() {
        Conversation active = newConversation(ConversationState.BOT_ACTIVE);

        assertThat(active.state().botMayRespond()).isTrue();
    }

    @Test
    void handoffPendingNeverResponds() {
        Conversation pending = newConversation(ConversationState.HANDOFF_PENDING);

        assertThat(pending.state().botMayRespond()).isFalse();
    }

    @Test
    void rejectsNullRequiredFields() {
        assertThatThrownBy(() -> new Conversation(null, botId, contactId, ConversationState.BOT_ACTIVE, 0L, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Conversation(id, null, contactId, ConversationState.BOT_ACTIVE, 0L, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Conversation(id, botId, null, ConversationState.BOT_ACTIVE, 0L, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Conversation(id, botId, contactId, null, 0L, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
