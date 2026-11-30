package io.sector7.bailey.app.security;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova a leitura de api_keys (V4__api_keys_schema.sql) contra um Postgres
 * real - precisa de text[] de verdade, que o H2 de teste nao reproduz com
 * fidelidade.
 */
@Testcontainers
class ApiKeyRepositoryTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private ApiKeyRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        DataSource dataSource = org.springframework.boot.jdbc.DataSourceBuilder.create()
                .url(postgres.getJdbcUrl())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        repository = new ApiKeyRepository(JdbcClient.create(dataSource));

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);

            try (PreparedStatement insertBot = conn.prepareStatement(
                    "INSERT INTO bots (id, name) VALUES ('clinica-sorriso', 'Assistente Clinica Sorriso')")) {
                insertBot.executeUpdate();
            }

            try (PreparedStatement insertActive = conn.prepareStatement(
                    "INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids) VALUES (?, 'chave-ativa', 'hash-ativo', ?, ?)")) {
                insertActive.setObject(1, UUID.randomUUID());
                insertActive.setArray(2, conn.createArrayOf("text", new String[] {"messages:write"}));
                insertActive.setArray(3, conn.createArrayOf("text", new String[] {"clinica-sorriso"}));
                insertActive.executeUpdate();
            }

            try (PreparedStatement insertRevoked = conn.prepareStatement(
                    "INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids, revoked_at) "
                            + "VALUES (?, 'chave-revogada', 'hash-revogado', ?, ?, now())")) {
                insertRevoked.setObject(1, UUID.randomUUID());
                insertRevoked.setArray(2, conn.createArrayOf("text", new String[] {"messages:write"}));
                insertRevoked.setArray(3, conn.createArrayOf("text", new String[] {"clinica-sorriso"}));
                insertRevoked.executeUpdate();
            }

            conn.commit();
        }
    }

    @Test
    void findsAnActiveKeyByItsHashWithScopesAndBotIds() {
        var found = repository.findActiveByHash("hash-ativo");

        assertThat(found).isPresent();
        assertThat(found.get().name()).isEqualTo("chave-ativa");
        assertThat(found.get().scopes()).containsExactly("messages:write");
        assertThat(found.get().botIds()).containsExactly("clinica-sorriso");
    }

    @Test
    void doesNotFindARevokedKey() {
        assertThat(repository.findActiveByHash("hash-revogado")).isEmpty();
    }

    @Test
    void doesNotFindAnUnknownHash() {
        assertThat(repository.findActiveByHash("hash-que-nao-existe")).isEmpty();
    }
}
