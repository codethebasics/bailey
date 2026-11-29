package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceRefTest {

    @Test
    void allowsOptionalFieldsToBeNull() {
        SourceRef source = new SourceRef("http", null, null);

        assertThat(source.kind()).isEqualTo("http");
        assertThat(source.channelAccountId()).isNull();
        assertThat(source.integratorId()).isNull();
    }

    @Test
    void rejectsNullKind() {
        assertThatThrownBy(() -> new SourceRef(null, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
