package io.sector7.bailey.core.port;

public interface LlmPort {

    LlmResponse generate(LlmRequest request);
}
