package io.sector7.bailey.app.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.sector7.bailey.adapters.events.outbox.PostgresOutboxEventPublisher;
import io.sector7.bailey.adapters.events.webhook.WebhookDeliveryJob;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.adapters.store.postgres.PostgresConversationStore;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.testsupport.FakeAlertPort;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova WebhookDeliveryJob (bailey-adapters) contra um Postgres real com
 * as migracoes de verdade (V3/V8/V9) e um webhook simulado por WireMock -
 * mesma combinacao de EndToEndWhatsAppFaqTest, aqui para o job de entrega
 * em vez do canal.
 */
@Testcontainers
class WebhookDeliveryJobTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String SECRET = "test-webhook-secret";

    private WireMockServer wireMock;
    private JdbcClient jdbcClient;
    private WebhookDeliveryJob job;
    private WebhookSubscriptionRepository subscriptions;
    private PostgresOutboxEventPublisher outbox;
    private Conversation conversation;
    private final BotId botId = new BotId("clinica-sorriso");
    private final FakeAlertPort alertPort = new FakeAlertPort();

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
        ObjectMapper objectMapper = new ObjectMapper();

        wireMock = new WireMockServer(0);
        wireMock.start();
        job = new WebhookDeliveryJob(jdbcClient, RestClient.create(), objectMapper, CLOCK, alertPort);
        subscriptions = new WebhookSubscriptionRepository(jdbcClient, objectMapper);
        outbox = new PostgresOutboxEventPublisher(jdbcClient, objectMapper);

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, :name)")
                .param("id", botId.value())
                .param("name", "Assistente Clinica Sorriso")
                .update();

        PostgresConversationStore conversationStore = new PostgresConversationStore(jdbcClient, objectMapper);
        Contact contact = conversationStore.findOrCreateContact(botId, new ContactRef("5561999990000", "5561999990000", "Ana"));
        conversation = conversationStore.findOrCreateConversation(botId, contact, new SourceRef("http", null, "n8n-exec-1"));
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    private UUID publishEvent(String eventType, Map<String, Object> payload) {
        UUID eventId = UUID.randomUUID();
        outbox.publish(List.of(new DomainEvent(eventId, eventType, NOW, botId, conversation.id(), payload)));
        return eventId;
    }

    @Test
    void deliversAMatchingEventToASubscribedWebhookAndMarksBothDelivered() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));
        subscriptions.create(botId, wireMock.baseUrl() + "/hooks", SECRET, List.of("handoff.requested"));
        UUID eventId = publishEvent("handoff.requested", Map.of("reason", "USER_REQUEST", "summary", "pediu atendente"));

        job.run();

        assertThat(outboxStatus(eventId)).isEqualTo("dispatched");
        assertThat(deliveryStatus(eventId)).isEqualTo("delivered");

        LoggedRequest received = wireMock.findAll(postRequestedFor(urlEqualTo("/hooks"))).get(0);
        assertThat(received.getHeader("X-Bailey-Event-Id")).isEqualTo(eventId.toString());
        assertThat(received.getHeader("X-Bailey-Timestamp")).isEqualTo(String.valueOf(NOW.getEpochSecond()));
        assertThat(received.getHeader("X-Bailey-Signature"))
                .isEqualTo(expectedSignature(received.getHeader("X-Bailey-Timestamp"), received.getBodyAsString()));

        wireMock.verify(postRequestedFor(urlEqualTo("/hooks"))
                .withRequestBody(matchingJsonPath("$.type", equalTo("handoff.requested")))
                .withRequestBody(matchingJsonPath("$.id", equalTo(eventId.toString())))
                .withRequestBody(matchingJsonPath("$.bot_id", equalTo(botId.value())))
                .withRequestBody(matchingJsonPath("$.payload.reason", equalTo("USER_REQUEST"))));
    }

    @Test
    void doesNotDeliverToASubscriptionForADifferentEventTypeButStillDispatchesTheEvent() {
        subscriptions.create(botId, wireMock.baseUrl() + "/hooks", SECRET, List.of("kb.miss"));
        UUID eventId = publishEvent("handoff.requested", Map.of());

        job.run();

        assertThat(outboxStatus(eventId)).isEqualTo("dispatched");
        wireMock.verify(0, postRequestedFor(urlEqualTo("/hooks")));
    }

    @Test
    void retriesWithBackoffOnFailureAndKeepsTheDeliveryPending() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(500)));
        subscriptions.create(botId, wireMock.baseUrl() + "/hooks", SECRET, List.of("handoff.requested"));
        UUID eventId = publishEvent("handoff.requested", Map.of());

        job.run();

        Map<String, Object> row = deliveryRow(eventId);
        assertThat(row.get("status")).isEqualTo("pending");
        assertThat(((Number) row.get("attempts")).intValue()).isEqualTo(1);
        assertThat(row.get("last_error")).isNotNull();
    }

    @Test
    void doesNotRetryBeforeTheBackoffWindowElapses() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(500)));
        subscriptions.create(botId, wireMock.baseUrl() + "/hooks", SECRET, List.of("handoff.requested"));
        publishEvent("handoff.requested", Map.of());

        job.run();
        wireMock.resetRequests();
        job.run();

        wireMock.verify(0, postRequestedFor(urlEqualTo("/hooks")));
    }

    @Test
    void marksAsDeadAfterExhaustingAllAttempts() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(500)));
        subscriptions.create(botId, wireMock.baseUrl() + "/hooks", SECRET, List.of("handoff.requested"));
        UUID eventId = publishEvent("handoff.requested", Map.of());

        for (int i = 0; i < WebhookDeliveryJob.MAX_ATTEMPTS; i++) {
            job.run();
            forceDeliveryDueNow(eventId);
        }

        assertThat(deliveryStatus(eventId)).isEqualTo("dead");
        assertThat(((Number) deliveryRow(eventId).get("attempts")).intValue()).isEqualTo(WebhookDeliveryJob.MAX_ATTEMPTS);
    }

    @Test
    void alertsWhenADeliveryIsMovedToTheDeadLetterQueue() {
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(500)));
        subscriptions.create(botId, wireMock.baseUrl() + "/hooks", SECRET, List.of("handoff.requested"));
        UUID eventId = publishEvent("handoff.requested", Map.of());

        for (int i = 0; i < WebhookDeliveryJob.MAX_ATTEMPTS; i++) {
            job.run();
            forceDeliveryDueNow(eventId);
        }

        assertThat(alertPort.alerts()).hasSize(1);
        assertThat(alertPort.alerts().get(0).message()).contains(eventId.toString(), "handoff.requested", botId.value());
    }

    private void forceDeliveryDueNow(UUID eventId) {
        jdbcClient.sql("""
                        UPDATE webhook_deliveries SET next_attempt_at = now()
                        WHERE event_id = :eventId AND status = 'pending'
                        """)
                .param("eventId", eventId)
                .update();
    }

    private String outboxStatus(UUID eventId) {
        return jdbcClient.sql("SELECT status FROM outbox_events WHERE id = :id")
                .param("id", eventId).query(String.class).single();
    }

    private String deliveryStatus(UUID eventId) {
        return (String) deliveryRow(eventId).get("status");
    }

    private Map<String, Object> deliveryRow(UUID eventId) {
        return jdbcClient.sql("SELECT status, attempts, last_error FROM webhook_deliveries WHERE event_id = :eventId")
                .param("eventId", eventId).query().singleRow();
    }

    private static String expectedSignature(String timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
