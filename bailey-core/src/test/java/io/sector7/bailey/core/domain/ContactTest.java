package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContactTest {

    private final ContactId id = new ContactId("5561999990000");

    @Test
    void storesValidContact() {
        Contact contact = new Contact(id, "5561999990000", "5561999990000", "Ana", false);

        assertThat(contact.name()).isEqualTo("Ana");
        assertThat(contact.optedOut()).isFalse();
    }

    @Test
    void allowsOptionalFieldsToBeNull() {
        Contact contact = new Contact(id, "5561999990000", null, null, false);

        assertThat(contact.phone()).isNull();
        assertThat(contact.name()).isNull();
    }

    @Test
    void rejectsNullRequiredFields() {
        assertThatThrownBy(() -> new Contact(null, "5561999990000", null, null, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Contact(id, null, null, null, false))
                .isInstanceOf(NullPointerException.class);
    }
}
