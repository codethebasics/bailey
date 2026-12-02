package io.sector7.bailey.app.scheduler;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova a entrega de webhook de verdade de ponta a ponta
 * (feature/adapter-webhook-delivery): o Scheduler real (SchedulerConfiguration)
 * - nao uma chamada direta a WebhookDeliveryJob.run() como em
 * WebhookDeliveryJobTest - recolhe um evento publicado via EventPublisher
 * e entrega pro webhook assinado, via a RecurringTask webhook_delivery.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false"
})
class WebhookDeliveryEndToEndTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    private static final BotId BOT_ID = new BotId("exemplo");

    @Autowired
    private WebhookSubscriptionRepository webhookSubscriptionRepository;

    @Autowired
    private EventPublisher eventPublisher;

    @Autowired
    private ConversationStore conversationStore;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcClient jdbcClient;

    private WireMockServer wireMock;
    private Conversation conversation;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        wireMock.stubFor(post(urlEqualTo("/hooks")).willReturn(aResponse().withStatus(200)));

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();

        Contact contact = conversationStore.findOrCreateContact(BOT_ID, new ContactRef("5561999990000", "5561999990000", "Ana"));
        conversation = conversationStore.findOrCreateConversation(BOT_ID, contact, new SourceRef("http", null, "n8n-exec-1"));
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void aPublishedEventIsDeliveredToASubscribedWebhookByTheRealScheduler() throws Exception {
        webhookSubscriptionRepository.create(
                BOT_ID, wireMock.baseUrl() + "/hooks", "segredo-e2e", List.of("kb.miss"));
        UUID eventId = UUID.randomUUID();
        eventPublisher.publish(List.of(
                new DomainEvent(eventId, "kb.miss", clock.instant(), BOT_ID, conversation.id(), Map.of("question", "atende sabado?"))));

        awaitUntil(() -> !wireMock.findAll(postRequestedFor(urlEqualTo("/hooks"))).isEmpty(), Duration.ofSeconds(20));

        assertThat(wireMock.findAll(postRequestedFor(urlEqualTo("/hooks")))).hasSize(1);
    }

    private static void awaitUntil(BooleanSupplier condition, Duration timeout) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Condicao nao satisfeita apos " + timeout);
    }
}
