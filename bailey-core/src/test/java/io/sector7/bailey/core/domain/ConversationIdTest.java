package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationIdTest {

    @Test
    void storesValidValue() {
        UUID uuid = UUID.randomUUID();

        assertThat(new ConversationId(uuid).value()).isEqualTo(uuid);
    }

    @Test
    void rejectsNullValue() {
        assertThatThrownBy(() -> new ConversationId(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void newIdGeneratesDistinctIds() {
        ConversationId first = ConversationId.newId();
        ConversationId second = ConversationId.newId();

        assertThat(first).isNotNull();
        assertThat(first.value()).isNotEqualTo(second.value());
    }
}
