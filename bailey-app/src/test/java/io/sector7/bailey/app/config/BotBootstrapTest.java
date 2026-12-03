package io.sector7.bailey.app.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o bootstrap do bot (achado ao rodar o smoke test de
 * docs/PROVISIONING_RUNBOOK.md): sem uma linha em `bots`, a primeira
 * mensagem de uma instância nova falha com violação de FK em
 * `conversations.bot_id` antes de qualquer conversa existir - `bots`
 * nunca é lida pela aplicação (só âncora de integridade referencial),
 * mas precisa existir mesmo assim.
 */
@Testcontainers
class BotBootstrapTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private JdbcClient jdbcClient;
    private final BotProperties botProperties = new BotProperties(
            "clinica-sorriso", "prompt", null, null, 1, null, null, null, null, null);

    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbcClient = JdbcClient.create(dataSource);
    }

    @Test
    void insertsTheConfiguredBotWhenItDoesNotExistYet() {
        new BotBootstrap(jdbcClient, botProperties).run(null);

        String name = jdbcClient.sql("SELECT name FROM bots WHERE id = :id")
                .param("id", "clinica-sorriso")
                .query(String.class).single();
        assertThat(name).isEqualTo("clinica-sorriso");
    }

    @Test
    void doesNotFailOrOverwriteWhenTheBotAlreadyExists() {
        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, 'Nome definido manualmente')")
                .param("id", "clinica-sorriso")
                .update();

        new BotBootstrap(jdbcClient, botProperties).run(null);

        long count = jdbcClient.sql("SELECT count(*) FROM bots WHERE id = :id")
                .param("id", "clinica-sorriso")
                .query(Long.class).single();
        assertThat(count).isEqualTo(1L);
        String name = jdbcClient.sql("SELECT name FROM bots WHERE id = :id")
                .param("id", "clinica-sorriso")
                .query(String.class).single();
        assertThat(name).isEqualTo("Nome definido manualmente");
    }
}
