package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HandoffDecisionTest {

    @Test
    void allowsOptionalDepartmentToBeNull() {
        HandoffDecision decision = new HandoffDecision(HandoffReason.KB_MISS, "Cliente perguntou sobre horario", null);

        assertThat(decision.reason()).isEqualTo(HandoffReason.KB_MISS);
        assertThat(decision.department()).isNull();
    }

    @Test
    void rejectsNullReason() {
        assertThatThrownBy(() -> new HandoffDecision(null, "resumo", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsNullSummary() {
        assertThatThrownBy(() -> new HandoffDecision(HandoffReason.USER_REQUEST, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
