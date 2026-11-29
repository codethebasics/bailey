package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.KnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgePort;

import java.util.List;

final class StaticKnowledgePort implements KnowledgePort {

    private List<KnowledgeChunk> chunks = List.of();

    void withChunks(List<KnowledgeChunk> chunks) {
        this.chunks = List.copyOf(chunks);
    }

    @Override
    public List<KnowledgeChunk> search(BotId botId, String query, int topK, double minScore) {
        return chunks.stream().limit(topK).toList();
    }

    @Override
    public void upsertDocument(KnowledgeDocument document) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void deleteDocument(BotId botId, String documentId) {
        throw new UnsupportedOperationException();
    }
}
