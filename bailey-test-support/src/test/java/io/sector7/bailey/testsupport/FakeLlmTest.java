package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.LlmMessage;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;
import io.sector7.bailey.core.port.LlmRole;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FakeLlmTest {

    @Test
    void defaultResponseHasNoMessagesAndNoHandoff() {
        FakeLlm llm = new FakeLlm();
        LlmRequest request = new LlmRequest("persona", List.of(), List.of(), "{}");

        LlmResponse response = llm.generate(request);

        assertThat(response.messages()).isEmpty();
        assertThat(response.handoff()).isNull();
    }

    @Test
    void respondWithReturnsConfiguredResponseAndRecordsLastRequest() {
        FakeLlm llm = new FakeLlm();
        LlmResponse configured = new LlmResponse(List.of(new ReplyPart.Text("ola")), List.of(), 0.9, null);
        llm.respondWith(configured);

        LlmRequest request = new LlmRequest("persona", List.of(new LlmMessage(LlmRole.USER, "oi")), List.of(), "{}");
        LlmResponse response = llm.generate(request);

        assertThat(response).isEqualTo(configured);
        assertThat(llm.lastRequest()).isEqualTo(request);
    }
}
