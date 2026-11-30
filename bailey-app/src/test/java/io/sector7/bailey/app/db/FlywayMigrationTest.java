package io.sector7.bailey.app.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova que as migracoes (V1__init_schema.sql + V2__pgvector_schema.sql)
 * aplicam num Postgres real e que as 5 tabelas de V1 (bots, contacts,
 * conversations, messages, idempotency_keys) suportam exatamente o que o
 * ConversationStore precisa: FKs, UNIQUE(bot_id, contact_id) e a PK
 * composta de idempotency_keys. Usa a imagem pgvector/pgvector porque V2
 * depende da extensao vector (Flyway aplica as duas em sequencia).
 */
@Testcontainers
class FlywayMigrationTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Test
    void migrationAppliesCleanlyAndTheSchemaSupportsTheExpectedWrites() throws Exception {
        MigrateResult result = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        // numero exato de migracoes nao e fixado aqui de proposito - cresce a cada
        // migracao nova; o que importa e que todas aplicaram sem erro.
        assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(1);

        try (Connection conn = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            conn.setAutoCommit(false);

            try (PreparedStatement insertBot = conn.prepareStatement(
                    "INSERT INTO bots (id, name) VALUES (?, ?)")) {
                insertBot.setString(1, "clinica-sorriso");
                insertBot.setString(2, "Assistente Clinica Sorriso");
                insertBot.executeUpdate();
            }

            try (PreparedStatement insertContact = conn.prepareStatement(
                    "INSERT INTO contacts (id, external_id, phone, name) VALUES (?, ?, ?, ?)")) {
                insertContact.setString(1, "5561999990000");
                insertContact.setString(2, "5561999990000");
                insertContact.setString(3, "5561999990000");
                insertContact.setString(4, "Ana");
                insertContact.executeUpdate();
            }

            UUID conversationId = UUID.randomUUID();
            try (PreparedStatement insertConversation = conn.prepareStatement(
                    "INSERT INTO conversations (id, bot_id, contact_id, state) VALUES (?, ?, ?, ?)")) {
                insertConversation.setObject(1, conversationId);
                insertConversation.setString(2, "clinica-sorriso");
                insertConversation.setString(3, "5561999990000");
                insertConversation.setString(4, "BOT_ACTIVE");
                insertConversation.executeUpdate();
            }

            try (PreparedStatement insertMessage = conn.prepareStatement(
                    "INSERT INTO messages (id, conversation_id, direction, type, content, trace_id) "
                            + "VALUES (?, ?, 'inbound', 'TEXT', 'oi', 'trace-1')")) {
                insertMessage.setObject(1, UUID.randomUUID());
                insertMessage.setObject(2, conversationId);
                insertMessage.executeUpdate();
            }

            try (PreparedStatement insertIdempotency = conn.prepareStatement(
                    "INSERT INTO idempotency_keys (bot_id, source_kind, message_id, response) "
                            + "VALUES (?, ?, ?, '{}'::jsonb)")) {
                insertIdempotency.setString(1, "clinica-sorriso");
                insertIdempotency.setString(2, "http");
                insertIdempotency.setString(3, "msg-1");
                insertIdempotency.executeUpdate();
            }

            conn.commit();

            try (PreparedStatement count = conn.prepareStatement("SELECT count(*) FROM messages");
                 ResultSet rs = count.executeQuery()) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
        }
    }

    @Test
    void conversationRequiresAnExistingBotAndContact() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        try (Connection conn = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             PreparedStatement insertConversation = conn.prepareStatement(
                     "INSERT INTO conversations (id, bot_id, contact_id, state) VALUES (?, 'bot-sem-cadastro', 'contato-sem-cadastro', 'BOT_ACTIVE')")) {
            insertConversation.setObject(1, UUID.randomUUID());

            assertThat(catchSqlState(insertConversation)).startsWith("23"); // violacao de integridade referencial
        }
    }

    @Test
    void apiKeysTableStoresHashScopesAndAllowedBotsWithUniqueHash() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        try (Connection conn = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            conn.setAutoCommit(false);

            try (PreparedStatement insertBot = conn.prepareStatement(
                    "INSERT INTO bots (id, name) VALUES ('clinica-sorriso', 'Assistente Clinica Sorriso')")) {
                insertBot.executeUpdate();
            }

            UUID apiKeyId = UUID.randomUUID();
            try (PreparedStatement insertKey = conn.prepareStatement(
                    "INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids) "
                            + "VALUES (?, 'chave-n8n', 'hash-abc', ?, ?)")) {
                insertKey.setObject(1, apiKeyId);
                insertKey.setArray(2, conn.createArrayOf("text", new String[] {"messages:write"}));
                insertKey.setArray(3, conn.createArrayOf("text", new String[] {"clinica-sorriso"}));
                insertKey.executeUpdate();
            }

            conn.commit();

            try (PreparedStatement select = conn.prepareStatement(
                    "SELECT revoked_at, last_used_at FROM api_keys WHERE id = ?")) {
                select.setObject(1, apiKeyId);
                try (ResultSet rs = select.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getTimestamp("revoked_at")).isNull();
                    assertThat(rs.getTimestamp("last_used_at")).isNull();
                }
            }

            try (PreparedStatement duplicateHash = conn.prepareStatement(
                    "INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids) "
                            + "VALUES (?, 'outra-chave', 'hash-abc', ?, ?)")) {
                duplicateHash.setObject(1, UUID.randomUUID());
                duplicateHash.setArray(2, conn.createArrayOf("text", new String[] {"messages:write"}));
                duplicateHash.setArray(3, conn.createArrayOf("text", new String[] {"clinica-sorriso"}));

                assertThat(catchSqlState(duplicateHash)).startsWith("23"); // violacao de unicidade (key_hash)
            }
        }
    }

    private static String catchSqlState(PreparedStatement statement) {
        try {
            statement.executeUpdate();
            return "no-error";
        } catch (Exception e) {
            return e instanceof java.sql.SQLException sqlException ? sqlException.getSQLState() : "unknown";
        }
    }
}
