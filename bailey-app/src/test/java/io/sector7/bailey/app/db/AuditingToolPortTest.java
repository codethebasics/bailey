package io.sector7.bailey.app.db;

import io.sector7.bailey.adapters.tools.AuditingToolPort;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova AuditingToolPort (bailey-adapters) contra o schema real de
 * V12__tool_calls_schema.sql - mesmo padrao de PostgresConversationStoreTest
 * (Testcontainers + Flyway direto, sem contexto Spring).
 */
@Testcontainers
class AuditingToolPortTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private JdbcClient jdbcClient;
    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final BotId botId = new BotId("clinica-sorriso");
    private final ToolContext ctx = new ToolContext(botId, ConversationId.newId());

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

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, :name)")
                .param("id", botId.value())
                .param("name", "Assistente Clinica Sorriso")
                .update();

        // tool_calls.conversation_id ganhou uma FK de verdade em V13 (cascade
        // delete por contato, LGPD) - precisa de uma conversa real pra apontar,
        // nao so um UUID qualquer como antes de V13 existir.
        jdbcClient.sql("INSERT INTO contacts (id, external_id, name) VALUES (:id, :externalId, 'Ana')")
                .param("id", "5561999990000")
                .param("externalId", "5561999990000")
                .update();
        jdbcClient.sql("INSERT INTO conversations (id, bot_id, contact_id, state) VALUES (:id, :botId, :contactId, 'BOT_ACTIVE')")
                .param("id", ctx.conversationId().value())
                .param("botId", botId.value())
                .param("contactId", "5561999990000")
                .update();
    }

    private static final class StubTool implements ToolPort {
        private final ToolResult result;
        private final RuntimeException toThrow;

        StubTool(ToolResult result) {
            this.result = result;
            this.toThrow = null;
        }

        StubTool(RuntimeException toThrow) {
            this.result = null;
            this.toThrow = toThrow;
        }

        @Override
        public String name() {
            return "consultar_horarios";
        }

        @Override
        public String description() {
            return "desc";
        }

        @Override
        public String inputJsonSchema() {
            return "{}";
        }

        @Override
        public ToolResult execute(String inputJson, ToolContext ctx) {
            if (toThrow != null) {
                throw toThrow;
            }
            return result;
        }
    }

    @Test
    void recordsASuccessfulExecution() {
        AuditingToolPort tool = new AuditingToolPort(
                new StubTool(new ToolResult(true, "{\"slots\":[\"10:00\"]}", null)), jdbcClient, clock);

        tool.execute("{\"date\":\"2026-12-05\"}", ctx);

        ToolCallRow row = selectRow(ctx);
        assertThat(row.toolName()).isEqualTo("consultar_horarios");
        assertThat(row.inputJson()).isEqualTo("{\"date\":\"2026-12-05\"}");
        assertThat(row.outputJson()).isEqualTo("{\"slots\":[\"10:00\"]}");
        assertThat(row.success()).isTrue();
        assertThat(row.error()).isNull();
        assertThat(row.durationMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void recordsAFailedExecutionReportedByTheToolItself() {
        AuditingToolPort tool = new AuditingToolPort(
                new StubTool(new ToolResult(false, "{}", "falha ao consultar")), jdbcClient, clock);

        tool.execute("{}", ctx);

        ToolCallRow row = selectRow(ctx);
        assertThat(row.success()).isFalse();
        assertThat(row.error()).isEqualTo("falha ao consultar");
    }

    @Test
    void recordsAFailureAndRethrowsWhenTheToolThrows() {
        AuditingToolPort tool = new AuditingToolPort(
                new StubTool(new IllegalStateException("explodiu")), jdbcClient, clock);

        assertThatThrownBy(() -> tool.execute("{}", ctx)).isInstanceOf(IllegalStateException.class);

        ToolCallRow row = selectRow(ctx);
        assertThat(row.success()).isFalse();
        assertThat(row.error()).isEqualTo("explodiu");
        assertThat(row.outputJson()).isNull();
    }

    @Test
    void delegatesNameDescriptionSchemaAndRequiresConfirmation() {
        AuditingToolPort tool = new AuditingToolPort(
                new StubTool(new ToolResult(true, "{}", null)), jdbcClient, clock);

        assertThat(tool.name()).isEqualTo("consultar_horarios");
        assertThat(tool.description()).isEqualTo("desc");
        assertThat(tool.inputJsonSchema()).isEqualTo("{}");
        assertThat(tool.requiresConfirmation()).isFalse();
    }

    private record ToolCallRow(String toolName, String inputJson, String outputJson,
                                boolean success, String error, long durationMs) {}

    private ToolCallRow selectRow(ToolContext ctx) {
        return jdbcClient.sql("SELECT tool_name, input_json, output_json, success, error, duration_ms "
                        + "FROM tool_calls WHERE conversation_id = :id")
                .param("id", ctx.conversationId().value())
                .query((rs, rowNum) -> new ToolCallRow(
                        rs.getString("tool_name"), rs.getString("input_json"), rs.getString("output_json"),
                        rs.getBoolean("success"), rs.getString("error"), rs.getLong("duration_ms")))
                .single();
    }
}
