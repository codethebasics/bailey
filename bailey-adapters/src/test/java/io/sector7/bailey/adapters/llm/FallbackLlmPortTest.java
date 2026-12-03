package io.sector7.bailey.adapters.llm;

import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FallbackLlmPortTest {

    private final LlmRequest request = new LlmRequest("persona", List.of(), List.of(), "{}");

    @Test
    void returnsThePrimaryResponseWithoutTouchingTheFallbackWhenThePrimarySucceeds() {
        LlmResponse primaryResponse = new LlmResponse(List.of(new ReplyPart.Text("ok")), List.of(), 0.9, null);
        AtomicInteger fallbackCalls = new AtomicInteger();
        LlmPort primary = req -> primaryResponse;
        LlmPort fallback = req -> {
            fallbackCalls.incrementAndGet();
            throw new AssertionError("fallback nao deveria ser chamado");
        };

        LlmResponse result = new FallbackLlmPort(primary, fallback).generate(request);

        assertThat(result).isEqualTo(primaryResponse);
        assertThat(fallbackCalls.get()).isZero();
    }

    @Test
    void fallsBackToTheSecondProviderWhenThePrimaryThrows() {
        LlmResponse fallbackResponse = new LlmResponse(List.of(new ReplyPart.Text("fallback ok")), List.of(), 0.7, null);
        LlmPort primary = req -> {
            throw new IllegalStateException("provedor principal fora do ar");
        };
        LlmPort fallback = req -> fallbackResponse;

        LlmResponse result = new FallbackLlmPort(primary, fallback).generate(request);

        assertThat(result).isEqualTo(fallbackResponse);
    }

    @Test
    void propagatesTheFallbackFailureWhenBothProvidersFail() {
        LlmPort primary = req -> {
            throw new IllegalStateException("provedor principal fora do ar");
        };
        LlmPort fallback = req -> {
            throw new IllegalStateException("fallback tambem fora do ar");
        };

        assertThatThrownBy(() -> new FallbackLlmPort(primary, fallback).generate(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("fallback tambem fora do ar");
    }
}
