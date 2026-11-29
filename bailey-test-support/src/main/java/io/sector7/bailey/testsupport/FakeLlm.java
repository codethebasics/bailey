package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;

import java.util.List;

/** LlmPort programavel para testes do Agent, sem chamar nenhum provedor real. */
public class FakeLlm implements LlmPort {

    private LlmResponse nextResponse = new LlmResponse(List.of(), List.of(), 0.0, null);
    private LlmRequest lastRequest;

    public void respondWith(LlmResponse response) {
        this.nextResponse = response;
    }

    @Override
    public LlmResponse generate(LlmRequest request) {
        this.lastRequest = request;
        return nextResponse;
    }

    public LlmRequest lastRequest() {
        return lastRequest;
    }
}
