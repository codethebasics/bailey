package io.sector7.bailey.adapters.knowledge.pgvector;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.KnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgePort;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * KnowledgePort via pgvector (Spring AI VectorStore), contra a tabela
 * vector_store criada por V2__pgvector_schema.sql (bailey-app).
 *
 * <p>O id interno do VectorStore e sempre um UUID gerado aqui, nao o
 * KnowledgeDocument.id() do core (que nao tem esse formato garantido);
 * a identidade de negocio fica na metadata ("document_id" + "bot_id"),
 * usada para filtrar busca e para localizar o que apagar/substituir no
 * upsert.
 */
public final class PgVectorKnowledgePort implements KnowledgePort {

    private static final String BOT_ID_KEY = "bot_id";
    private static final String DOCUMENT_ID_KEY = "document_id";

    private final VectorStore vectorStore;

    public PgVectorKnowledgePort(VectorStore vectorStore) {
        this.vectorStore = Objects.requireNonNull(vectorStore, "vectorStore");
    }

    @Override
    public List<KnowledgeChunk> search(BotId botId, String query, int topK, double minScore) {
        Filter.Expression filter = new FilterExpressionBuilder().eq(BOT_ID_KEY, botId.value()).build();

        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(minScore)
                .filterExpression(filter)
                .build();

        return vectorStore.similaritySearch(request).stream()
                .map(doc -> new KnowledgeChunk(
                        String.valueOf(doc.getMetadata().get(DOCUMENT_ID_KEY)),
                        doc.getText(),
                        doc.getScore() == null ? 0.0 : doc.getScore(),
                        doc.getMetadata()))
                .toList();
    }

    @Override
    public void upsertDocument(KnowledgeDocument document) {
        deleteDocument(document.botId(), document.id());

        Map<String, Object> metadata = new LinkedHashMap<>(document.metadata());
        metadata.put(BOT_ID_KEY, document.botId().value());
        metadata.put(DOCUMENT_ID_KEY, document.id());

        vectorStore.add(List.of(new Document(UUID.randomUUID().toString(), document.content(), metadata)));
    }

    @Override
    public void deleteDocument(BotId botId, String documentId) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Filter.Expression filter = b.and(b.eq(BOT_ID_KEY, botId.value()), b.eq(DOCUMENT_ID_KEY, documentId)).build();
        vectorStore.delete(filter);
    }
}
