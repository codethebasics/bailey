package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.KnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgePort;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** KnowledgePort em memoria: `search` devolve os chunks configurados via {@link #withChunks}, ignorando a query. */
public class FakeKnowledgePort implements KnowledgePort {

    private List<KnowledgeChunk> configuredChunks = List.of();
    private final Map<String, KnowledgeDocument> documents = new LinkedHashMap<>();

    public void withChunks(List<KnowledgeChunk> chunks) {
        this.configuredChunks = List.copyOf(chunks);
    }

    @Override
    public List<KnowledgeChunk> search(BotId botId, String query, int topK, double minScore) {
        return configuredChunks.stream().limit(topK).toList();
    }

    @Override
    public void upsertDocument(KnowledgeDocument document) {
        documents.put(document.botId().value() + "|" + document.id(), document);
    }

    @Override
    public void deleteDocument(BotId botId, String documentId) {
        documents.remove(botId.value() + "|" + documentId);
    }

    public List<KnowledgeDocument> documents() {
        return List.copyOf(documents.values());
    }
}
