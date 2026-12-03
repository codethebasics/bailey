package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.KnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgePort;

import java.util.ArrayList;
import java.util.List;

final class StaticKnowledgePort implements KnowledgePort {

    private List<KnowledgeChunk> chunks = List.of();
    private final List<KnowledgeDocument> upsertedDocuments = new ArrayList<>();
    private final List<String> deletedDocumentIds = new ArrayList<>();

    void withChunks(List<KnowledgeChunk> chunks) {
        this.chunks = List.copyOf(chunks);
    }

    @Override
    public List<KnowledgeChunk> search(BotId botId, String query, int topK, double minScore) {
        return chunks.stream().limit(topK).toList();
    }

    @Override
    public void upsertDocument(KnowledgeDocument document) {
        upsertedDocuments.add(document);
    }

    @Override
    public void deleteDocument(BotId botId, String documentId) {
        deletedDocumentIds.add(documentId);
    }

    List<KnowledgeDocument> upsertedDocuments() {
        return List.copyOf(upsertedDocuments);
    }

    List<String> deletedDocumentIds() {
        return List.copyOf(deletedDocumentIds);
    }
}
