package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationSnapshotTest {

    private final ConversationId id = ConversationId.newId();
    private final BotId botId = new BotId("clinica-sorriso");
    private final ContactRef contact = new ContactRef("5561999990000", null, "Ana");

    @Test
    void defensivelyCopiesRecentMessages() {
        ConversationSnapshot snapshot = new ConversationSnapshot(id, botId, contact, List.of("oi", "tudo bem?"));

        assertThat(snapshot.recentMessages()).containsExactly("oi", "tudo bem?");
        assertThatThrownBy(() -> snapshot.recentMessages().add("nova"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullRequiredFields() {
        assertThatThrownBy(() -> new ConversationSnapshot(null, botId, contact, List.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ConversationSnapshot(id, null, contact, List.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ConversationSnapshot(id, botId, null, List.of()))
                .isInstanceOf(NullPointerException.class);
    }
}
