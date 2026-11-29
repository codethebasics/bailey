package io.sector7.bailey.core.port;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmRequestTest {

    @Test
    void defensivelyCopiesMessagesAndTools() {
        List<LlmMessage> mutableMessages = new ArrayList<>();
        mutableMessages.add(new LlmMessage(LlmRole.USER, "oi"));

        LlmRequest request = new LlmRequest("persona", mutableMessages, List.of(), "{}");
        mutableMessages.add(new LlmMessage(LlmRole.ASSISTANT, "ola"));

        assertThat(request.messages()).hasSize(1);
        assertThatThrownBy(() -> request.messages().add(new LlmMessage(LlmRole.USER, "x")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullSystemPromptOrSchema() {
        assertThatThrownBy(() -> new LlmRequest(null, List.of(), List.of(), "{}"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new LlmRequest("persona", List.of(), List.of(), null))
                .isInstanceOf(NullPointerException.class);
    }
}
