package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContactRefTest {

    @Test
    void allowsOptionalFieldsToBeNull() {
        ContactRef contact = new ContactRef("5561999990000", null, null);

        assertThat(contact.externalId()).isEqualTo("5561999990000");
        assertThat(contact.phone()).isNull();
        assertThat(contact.name()).isNull();
    }

    @Test
    void rejectsNullExternalId() {
        assertThatThrownBy(() -> new ContactRef(null, "5561999990000", "Ana"))
                .isInstanceOf(NullPointerException.class);
    }
}
