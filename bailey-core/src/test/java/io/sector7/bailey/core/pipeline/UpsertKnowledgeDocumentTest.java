package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeDocument;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class UpsertKnowledgeDocumentTest {

    private final StaticKnowledgePort knowledge = new StaticKnowledgePort();
    private final UpsertKnowledgeDocument upsert = new UpsertKnowledgeDocument(knowledge);

    @Test
    void delegatesToTheKnowledgePort() {
        KnowledgeDocument document = new KnowledgeDocument("doc-1", new BotId("clinica-sorriso"), "conteudo", Map.of());

        upsert.upsert(document);

        assertThat(knowledge.upsertedDocuments()).containsExactly(document);
    }
}
