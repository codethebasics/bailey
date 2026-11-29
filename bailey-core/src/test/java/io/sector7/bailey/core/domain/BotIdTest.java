package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BotIdTest {

    @Test
    void storesValidValue() {
        BotId id = new BotId("clinica-sorriso");

        assertThat(id.value()).isEqualTo("clinica-sorriso");
    }

    @Test
    void rejectsNullValue() {
        assertThatThrownBy(() -> new BotId(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsBlankValue() {
        assertThatThrownBy(() -> new BotId("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
