package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DeleteKnowledgeDocumentTest {

    private final StaticKnowledgePort knowledge = new StaticKnowledgePort();
    private final DeleteKnowledgeDocument delete = new DeleteKnowledgeDocument(knowledge);

    @Test
    void delegatesToTheKnowledgePort() {
        delete.delete(new BotId("clinica-sorriso"), "doc-1");

        assertThat(knowledge.deletedDocumentIds()).containsExactly("doc-1");
    }
}
