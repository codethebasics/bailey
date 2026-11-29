package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.KnowledgeDocument;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FakeKnowledgePortTest {

    private final BotId botId = new BotId("clinica-sorriso");

    @Test
    void searchReturnsEmptyWhenNoChunksConfigured() {
        FakeKnowledgePort kb = new FakeKnowledgePort();

        assertThat(kb.search(botId, "horario", 5, 0.75)).isEmpty();
    }

    @Test
    void searchReturnsConfiguredChunksLimitedByTopK() {
        FakeKnowledgePort kb = new FakeKnowledgePort();
        kb.withChunks(List.of(
                new KnowledgeChunk("doc-1", "atendemos sabado", 0.9, Map.of()),
                new KnowledgeChunk("doc-2", "horario de funcionamento", 0.8, Map.of())));

        assertThat(kb.search(botId, "sabado", 1, 0.5)).hasSize(1);
    }

    @Test
    void upsertAndDeleteDocumentTrackState() {
        FakeKnowledgePort kb = new FakeKnowledgePort();
        KnowledgeDocument document = new KnowledgeDocument("doc-1", botId, "conteudo", Map.of());

        kb.upsertDocument(document);
        assertThat(kb.documents()).containsExactly(document);

        kb.deleteDocument(botId, "doc-1");
        assertThat(kb.documents()).isEmpty();
    }
}
