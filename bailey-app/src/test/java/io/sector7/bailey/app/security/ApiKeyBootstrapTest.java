package io.sector7.bailey.app.security;

import io.sector7.bailey.app.config.BotProperties;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Array;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o bootstrap de API key (M6, `IMPLEMENTATION_CHECKLIST.md`
 * seção "Provisionamento automatizado"): sem ele, a primeira chave de
 * uma instância nova só existe via INSERT manual - inviável pra um
 * painel/orquestrador que provisiona instâncias por automação.
 */
@Testcontainers
class ApiKeyBootstrapTest {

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
    void insertsAKeyWithAllScopesWhenTheRawKeyIsConfiguredAndTheTableIsEmpty() {
        new ApiKeyBootstrap(jdbcClient, botProperties, "chave-de-bootstrap").run(null);

        Map<String, Object> row = jdbcClient.sql("SELECT key_hash, scopes, bot_ids FROM api_keys").query().singleRow();
        assertThat(row.get("key_hash")).isEqualTo(ApiKeyHasher.hash("chave-de-bootstrap"));
        assertThat(toList(row.get("scopes"))).containsExactlyInAnyOrder(
                "messages:write", "events:manage", "handoff:write", "kb:write", "lgpd:write");
        assertThat(toList(row.get("bot_ids"))).containsExactly("clinica-sorriso");
    }

    @Test
    void doesNothingWhenTheRawKeyIsBlank() {
        new ApiKeyBootstrap(jdbcClient, botProperties, "").run(null);
        new ApiKeyBootstrap(jdbcClient, botProperties, null).run(null);

        long count = jdbcClient.sql("SELECT count(*) FROM api_keys").query(Long.class).single();
        assertThat(count).isZero();
    }

    @Test
    void doesNotInsertAgainWhenTheTableAlreadyHasAKey() {
        new ApiKeyBootstrap(jdbcClient, botProperties, "primeira-chave").run(null);
        new ApiKeyBootstrap(jdbcClient, botProperties, "segunda-chave").run(null);

        long count = jdbcClient.sql("SELECT count(*) FROM api_keys").query(Long.class).single();
        assertThat(count).isEqualTo(1L);
        String keyHash = jdbcClient.sql("SELECT key_hash FROM api_keys").query(String.class).single();
        assertThat(keyHash).isEqualTo(ApiKeyHasher.hash("primeira-chave"));
    }

    @SuppressWarnings("unchecked")
    private static List<String> toList(Object sqlArray) {
        try {
            return List.of((String[]) ((Array) sqlArray).getArray());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
