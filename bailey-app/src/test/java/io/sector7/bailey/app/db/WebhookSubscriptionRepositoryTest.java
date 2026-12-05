package io.sector7.bailey.app.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscription;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.core.domain.BotId;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova WebhookSubscriptionRepository (V8__webhook_subscriptions_schema.sql)
 * contra um Postgres real - precisa de jsonb de verdade.
 */
@Testcontainers
class WebhookSubscriptionRepositoryTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private WebhookSubscriptionRepository repository;
    private JdbcClient jdbcClient;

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
        jdbcClient = JdbcClient.create(dataSource);
        repository = new WebhookSubscriptionRepository(jdbcClient, new ObjectMapper());

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, :name)")
                .param("id", botId.value())
                .param("name", "Assistente Clinica Sorriso")
                .update();
    }

    @Test
    void createPersistsTheSubscriptionAndReturnsItWithAGeneratedId() {
        WebhookSubscription subscription = repository.create(
                botId, "https://crm.cliente.com/webhooks", "segredo-123", List.of("handoff.requested", "kb.miss"));

        assertThat(subscription.id()).isNotBlank();
        assertThat(subscription.botId()).isEqualTo(botId);
        assertThat(subscription.url()).isEqualTo("https://crm.cliente.com/webhooks");
        assertThat(subscription.eventTypes()).containsExactly("handoff.requested", "kb.miss");
    }

    @Test
    void createPersistsTheRowInTheDatabase() {
        WebhookSubscription subscription = repository.create(
                botId, "https://crm.cliente.com/webhooks", "segredo-123", List.of("handoff.requested"));

        Map<String, Object> row = jdbcClient.sql("SELECT bot_id, url, secret, event_types::text AS event_types "
                        + "FROM webhook_subscriptions WHERE id = :id")
                .param("id", java.util.UUID.fromString(subscription.id()))
                .query()
                .singleRow();

        assertThat(row.get("bot_id")).isEqualTo(botId.value());
        assertThat(row.get("url")).isEqualTo("https://crm.cliente.com/webhooks");
        assertThat(row.get("secret")).isEqualTo("segredo-123");
        assertThat(row.get("event_types")).isEqualTo("[\"handoff.requested\"]");
    }

    @Test
    void deleteRemovesAnExistingSubscriptionAndReturnsTrue() {
        WebhookSubscription subscription = repository.create(
                botId, "https://crm.cliente.com/webhooks", "segredo-123", List.of("handoff.requested"));

        boolean deleted = repository.delete(botId, java.util.UUID.fromString(subscription.id()));

        assertThat(deleted).isTrue();
        long remaining = jdbcClient.sql("SELECT count(*) FROM webhook_subscriptions WHERE id = :id")
                .param("id", java.util.UUID.fromString(subscription.id()))
                .query(Long.class)
                .single();
        assertThat(remaining).isZero();
    }

    @Test
    void deleteReturnsFalseWhenTheSubscriptionDoesNotExist() {
        boolean deleted = repository.delete(botId, java.util.UUID.randomUUID());

        assertThat(deleted).isFalse();
    }

    @Test
    void deleteDoesNotRemoveASubscriptionBelongingToAnotherBot() {
        BotId otherBotId = new BotId("outra-clinica");
        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, :name)")
                .param("id", otherBotId.value())
                .param("name", "Outra Clinica")
                .update();
        WebhookSubscription subscription = repository.create(
                otherBotId, "https://crm.cliente.com/webhooks", "segredo-123", List.of("handoff.requested"));

        boolean deleted = repository.delete(botId, java.util.UUID.fromString(subscription.id()));

        assertThat(deleted).isFalse();
    }
}
