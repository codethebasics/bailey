package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.pipeline.HandoffTimeout;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Executa o job {@code release_handoff_timeout} (agendado por
 * {@link HandoffTimeout}, feature/channel-handoff-api) quando ele dispara:
 * libera a conversa de volta pro bot via {@link ReleaseHandoff}, que ja e
 * idempotente por desenho - se um atendente ja assumiu/liberou antes, so
 * encontra um no-op, sem necessidade de cancelar o job.
 */
public final class ReleaseHandoffTimeoutHandler {

    private final ReleaseHandoff releaseHandoff;

    public ReleaseHandoffTimeoutHandler(ReleaseHandoff releaseHandoff) {
        this.releaseHandoff = Objects.requireNonNull(releaseHandoff, "releaseHandoff");
    }

    public void handle(Map<String, Object> data) {
        Objects.requireNonNull(data, "data");
        ConversationId conversationId = new ConversationId(UUID.fromString(String.valueOf(data.get("conversationId"))));
        releaseHandoff.release(conversationId, "timeout");
    }
}
