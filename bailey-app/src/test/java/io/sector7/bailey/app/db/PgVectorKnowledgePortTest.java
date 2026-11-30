package io.sector7.bailey.app.db;

import io.sector7.bailey.adapters.knowledge.pgvector.PgVectorKnowledgePort;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.KnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgePort;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova PgVectorKnowledgePort contra um Postgres com a extensao pgvector
 * real (Testcontainers), com um EmbeddingModel falso e deterministico (sem
 * chamar nenhum provedor de IA - AGENTS.md). Como o vetor do texto e
 * determinado so pelo hash do texto, usamos o mesmo texto como pergunta e
 * como conteudo do documento para garantir similaridade de cosseno = 1.0.
 */
@Testcontainers
class PgVectorKnowledgePortTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private KnowledgePort knowledgePort;

    private final BotId botId = new BotId("clinica-sorriso");

    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

        VectorStore vectorStore = PgVectorStore.builder(jdbcTemplate, new FakeEmbeddingModel())
                .initializeSchema(false)
                .dimensions(1536)
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
                .build();

        knowledgePort = new PgVectorKnowledgePort(vectorStore);
    }

    @Test
    void searchFindsAnUpsertedDocumentScopedByBot() {
        String content = "Atendemos sabado das 8h as 12h.";
        knowledgePort.upsertDocument(new KnowledgeDocument("doc-1", botId, content, Map.of()));

        List<KnowledgeChunk> result = knowledgePort.search(botId, content, 5, 0.9);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).documentId()).isEqualTo("doc-1");
        assertThat(result.get(0).content()).isEqualTo(content);
        assertThat(result.get(0).score()).isGreaterThan(0.99);
    }

    @Test
    void searchDoesNotLeakDocumentsFromAnotherBot() {
        String content = "Atendemos sabado das 8h as 12h.";
        knowledgePort.upsertDocument(new KnowledgeDocument("doc-1", botId, content, Map.of()));

        List<KnowledgeChunk> result = knowledgePort.search(new BotId("outro-bot"), content, 5, 0.9);

        assertThat(result).isEmpty();
    }

    @Test
    void searchRespectsTheMinScoreThreshold() {
        knowledgePort.upsertDocument(new KnowledgeDocument("doc-1", botId, "conteudo armazenado", Map.of()));

        List<KnowledgeChunk> result = knowledgePort.search(botId, "pergunta sem nenhuma relacao", 5, 0.9);

        assertThat(result).isEmpty();
    }

    @Test
    void upsertReplacesThePreviousVersionOfTheSameDocument() {
        knowledgePort.upsertDocument(new KnowledgeDocument("doc-1", botId, "versao antiga", Map.of()));
        knowledgePort.upsertDocument(new KnowledgeDocument("doc-1", botId, "versao antiga", Map.of("version", 2)));

        List<KnowledgeChunk> result = knowledgePort.search(botId, "versao antiga", 5, 0.9);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).metadata()).containsEntry("version", 2);
    }

    @Test
    void deleteDocumentRemovesItFromSearchResults() {
        String content = "informacao a ser removida";
        knowledgePort.upsertDocument(new KnowledgeDocument("doc-1", botId, content, Map.of()));

        knowledgePort.deleteDocument(botId, "doc-1");

        assertThat(knowledgePort.search(botId, content, 5, 0.9)).isEmpty();
    }
}
