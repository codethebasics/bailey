package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContactIdTest {

    @Test
    void storesValidValue() {
        assertThat(new ContactId("5561999990000").value()).isEqualTo("5561999990000");
    }

    @Test
    void rejectsNullValue() {
        assertThatThrownBy(() -> new ContactId(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsBlankValue() {
        assertThatThrownBy(() -> new ContactId(""))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
