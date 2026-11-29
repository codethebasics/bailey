package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;

import java.util.Map;
import java.util.Objects;

public record KnowledgeDocument(String id, BotId botId, String content, Map<String, Object> metadata) {

    public KnowledgeDocument {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(content, "content");
        metadata = Map.copyOf(metadata);
    }
}
