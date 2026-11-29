package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;

import java.util.List;

public interface KnowledgePort {

    List<KnowledgeChunk> search(BotId botId, String query, int topK, double minScore);

    void upsertDocument(KnowledgeDocument document);

    void deleteDocument(BotId botId, String documentId);
}
