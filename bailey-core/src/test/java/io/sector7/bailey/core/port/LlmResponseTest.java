package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.ReplyPart;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmResponseTest {

    @Test
    void allowsNullHandoff() {
        LlmResponse response = new LlmResponse(List.of(new ReplyPart.Text("ola")), List.of(), 0.95, null);

        assertThat(response.handoff()).isNull();
        assertThat(response.confidence()).isEqualTo(0.95);
    }

    @Test
    void defensivelyCopiesMessagesAndToolCalls() {
        List<ReplyPart> mutableMessages = new ArrayList<>();
        mutableMessages.add(new ReplyPart.Text("ola"));

        LlmResponse response = new LlmResponse(mutableMessages, List.of(), 1.0, null);
        mutableMessages.add(new ReplyPart.Text("outra"));

        assertThat(response.messages()).hasSize(1);
        assertThatThrownBy(() -> response.toolCalls().add(new ToolCallRequest("x", "{}")))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
