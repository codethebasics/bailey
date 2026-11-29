package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Duble local de {@link LlmPort} (mesma razao do {@link InMemoryConversationStore}):
 * bailey-core nao pode depender de bailey-test-support. Devolve uma resposta por
 * chamada, na ordem configurada; a ultima resposta configurada se repete se a fila
 * acabar antes do teste parar de chamar generate().
 */
final class ScriptedLlm implements LlmPort {

    private final Deque<LlmResponse> queue = new ArrayDeque<>();
    private final List<LlmRequest> requests = new ArrayList<>();
    private LlmResponse lastDequeued;

    void willReturn(LlmResponse... responses) {
        for (LlmResponse response : responses) {
            queue.add(response);
        }
    }

    @Override
    public LlmResponse generate(LlmRequest request) {
        requests.add(request);
        if (!queue.isEmpty()) {
            lastDequeued = queue.poll();
        }
        return lastDequeued;
    }

    List<LlmRequest> requests() {
        return List.copyOf(requests);
    }

    int callCount() {
        return requests.size();
    }
}
