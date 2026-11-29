package io.sector7.bailey.core.port;

import java.util.Map;
import java.util.Objects;

public record KnowledgeChunk(String documentId, String content, double score, Map<String, Object> metadata) {

    public KnowledgeChunk {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(content, "content");
        metadata = Map.copyOf(metadata);
    }
}
