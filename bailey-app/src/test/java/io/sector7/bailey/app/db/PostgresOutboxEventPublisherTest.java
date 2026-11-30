package io.sector7.bailey.app.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.events.outbox.PostgresOutboxEventPublisher;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.EventPublisher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova PostgresOutboxEventPublisher contra um Postgres real
 * (Testcontainers): grava no outbox, com status inicial 'pending' e o
 * payload rastreavel, e respeita a FK para bots/conversations.
 */
@Testcontainers
class PostgresOutboxEventPublisherTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private JdbcClient jdbcClient;
    private EventPublisher publisher;

    private final String botId = "clinica-sorriso";
    private ConversationId conversationId;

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
        publisher = new PostgresOutboxEventPublisher(jdbcClient, new ObjectMapper());

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, 'Assistente Clinica Sorriso')")
                .param("id", botId).update();

        conversationId = ConversationId.newId();
        jdbcClient.sql("INSERT INTO contacts (id, external_id) VALUES ('5561999990000', '5561999990000')").update();
        jdbcClient.sql("INSERT INTO conversations (id, bot_id, contact_id, state) VALUES (:id, :botId, '5561999990000', 'BOT_ACTIVE')")
                .param("id", conversationId.value())
                .param("botId", botId)
                .update();
    }

    @Test
    void publishInsertsAPendingOutboxRowWithTheEventPayload() {
        DomainEvent event = new DomainEvent(UUID.randomUUID(), "reply.generated", Instant.parse("2026-11-30T12:00:00Z"),
                new io.sector7.bailey.core.domain.BotId(botId), conversationId, Map.of("message_count", 1));

        publisher.publish(List.of(event));

        Map<String, Object> row = jdbcClient.sql("SELECT event_type, status, payload::text AS payload FROM outbox_events WHERE id = :id")
                .param("id", event.id())
                .query()
                .singleRow();

        assertThat(row.get("event_type")).isEqualTo("reply.generated");
        assertThat(row.get("status")).isEqualTo("pending");
        assertThat((String) row.get("payload")).contains("message_count");
    }

    @Test
    void publishInsertsEachEventOfABatch() {
        DomainEvent first = new DomainEvent(UUID.randomUUID(), "reply.generated", Instant.now(),
                new io.sector7.bailey.core.domain.BotId(botId), conversationId, Map.of());
        DomainEvent second = new DomainEvent(UUID.randomUUID(), "handoff.requested", Instant.now(),
                new io.sector7.bailey.core.domain.BotId(botId), conversationId, Map.of("reason", "USER_REQUEST"));

        publisher.publish(List.of(first, second));

        Long count = (Long) jdbcClient.sql("SELECT count(*) FROM outbox_events WHERE conversation_id = :conversationId")
                .param("conversationId", conversationId.value())
                .query()
                .singleValue();
        assertThat(count).isEqualTo(2L);
    }

    @Test
    void publishRejectsAnEventForAnUnknownBot() {
        DomainEvent event = new DomainEvent(UUID.randomUUID(), "reply.generated", Instant.now(),
                new io.sector7.bailey.core.domain.BotId("bot-sem-cadastro"), conversationId, Map.of());

        assertThatThrownBy(() -> publisher.publish(List.of(event)))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
