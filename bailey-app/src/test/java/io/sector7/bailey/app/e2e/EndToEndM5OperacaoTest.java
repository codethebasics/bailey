package io.sector7.bailey.app.e2e;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.adapters.events.webhook.WebhookDeliveryJob;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.app.scheduler.MessageRetentionHandler;
import io.sector7.bailey.app.security.ApiKeyHasher;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Entrega do marco M5 (Operação, feature/e2e-m5-operacao): as três
 * capacidades do marco coexistindo no mesmo contexto Spring/Postgres de
 * verdade - KB administrada via API (seção 24), retenção expurgando uma
 * mensagem vencida (seção 22/25) e um alerta de verdade disparado por
 * uma falha simulada (seção 26, DLQ do WebhookDeliveryJob). Cada peça já
 * tem sua própria prova isolada (KnowledgeAdminControllerTest,
 * PostgresConversationStoreTest, WebhookDeliveryJobTest) - aqui o que
 * importa é que elas funcionam juntas, compostas pelo Spring de verdade,
 * não reprovar a mecânica de cada uma.
 *
 * <p>Retenção e alerta não esperam o Scheduler real (FixedDelay de 24h/
 * 10s tornaria o teste lento ou, no caso da retenção, impraticável - ver
 * Histórico de feature/app-business-metrics): os beans reais
 * (MessageRetentionHandler, WebhookDeliveryJob) são chamados direto,
 * como SchedulerConfiguration os chamaria quando a RecurringTask
 * dispara - só a execução agendada em si já foi provada em
 * WebhookDeliveryEndToEndTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.bot.retention-days=1"
})
class EndToEndM5OperacaoTest {

    private static final String RAW_API_KEY = "chave-e2e-m5";
    private static final BotId BOT_ID = new BotId("exemplo");

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static WireMockServer wireMock;

    @BeforeAll
    static void startWireMock() {
        wireMock = new WireMockServer(0);
        wireMock.start();
    }

    @AfterAll
    static void stopWireMock() {
        wireMock.stop();
    }

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");

        // AlertPort real (TelegramAlertPort) apontando pro mesmo WireMock do
        // webhook assinado - baseUrl parametrizavel desde feature/app-alert-triggers
        // exatamente pra isso (ver javadoc de TelegramAlertPort).
        registry.add("bailey.alert.telegram.bot-token", () -> "token-e2e");
        registry.add("bailey.alert.telegram.chat-id", () -> "chat-e2e");
        registry.add("bailey.alert.telegram.base-url", () -> wireMock.baseUrl());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ConversationStore conversationStore;

    @Autowired
    private EventPublisher eventPublisher;

    @Autowired
    private WebhookSubscriptionRepository webhookSubscriptionRepository;

    @Autowired
    private WebhookDeliveryJob webhookDeliveryJob;

    @Autowired
    private MessageRetentionHandler messageRetentionHandler;

    private Conversation conversation;

    @BeforeEach
    void setUp() {
        wireMock.resetAll();

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();
        jdbcClient.sql("""
                        INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids)
                        VALUES (:id, 'chave-e2e', :hash, ARRAY['kb:write'], ARRAY['exemplo'])
                        ON CONFLICT (key_hash) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("hash", ApiKeyHasher.hash(RAW_API_KEY))
                .update();

        Contact contact = conversationStore.findOrCreateContact(BOT_ID, new ContactRef("5561999990000", "5561999990000", "Ana"));
        conversation = conversationStore.findOrCreateConversation(BOT_ID, contact, new SourceRef("http", null, "n8n-exec-1"));
    }

    @Test
    void administersKnowledgePurgesExpiredMessagesAndAlertsOnADeadLetterDelivery() throws Exception {
        upsertAndDeleteAKnowledgeDocumentViaTheAdminApi();
        retentionPurgesOnlyTheExpiredMessage();
        aDeadLetteredWebhookDeliveryAlertsViaTelegram();
    }

    private void upsertAndDeleteAKnowledgeDocumentViaTheAdminApi() throws Exception {
        mockMvc.perform(post("/v1/kb/documents")
                        .header("Authorization", "Bearer " + RAW_API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id": "doc-horario", "content": "Atendemos de segunda a sabado."}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/v1/kb/documents/doc-horario")
                        .header("Authorization", "Bearer " + RAW_API_KEY))
                .andExpect(status().isNoContent());
    }

    private void retentionPurgesOnlyTheExpiredMessage() {
        insertMessageWithCreatedAt("msg-vencida", Instant.now().minus(Duration.ofDays(2)));
        insertMessageWithCreatedAt("msg-recente", Instant.now());

        messageRetentionHandler.run();

        List<String> remainingTraceIds = jdbcClient.sql("SELECT trace_id FROM messages WHERE conversation_id = :id")
                .param("id", conversation.id().value())
                .query(String.class).list();
        assertThat(remainingTraceIds).containsExactly("msg-recente");
    }

    private void insertMessageWithCreatedAt(String traceId, Instant createdAt) {
        jdbcClient.sql("""
                        INSERT INTO messages (id, conversation_id, direction, type, content, trace_id, created_at)
                        VALUES (:id, :conversationId, 'inbound', 'TEXT', 'oi', :traceId, :createdAt)
                        """)
                .param("id", UUID.randomUUID())
                .param("conversationId", conversation.id().value())
                .param("traceId", traceId)
                .param("createdAt", Timestamp.from(createdAt))
                .update();
    }

    private void aDeadLetteredWebhookDeliveryAlertsViaTelegram() {
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/hooks"))
                .willReturn(aResponse().withStatus(500)));
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/bottoken-e2e/sendMessage"))
                .willReturn(aResponse().withStatus(200)));
        webhookSubscriptionRepository.create(BOT_ID, wireMock.baseUrl() + "/hooks", "segredo-e2e", List.of("kb.miss"));
        UUID eventId = UUID.randomUUID();
        eventPublisher.publish(List.of(
                new DomainEvent(eventId, "kb.miss", Instant.now(), BOT_ID, conversation.id(), Map.of())));

        for (int i = 0; i < WebhookDeliveryJob.MAX_ATTEMPTS; i++) {
            webhookDeliveryJob.run();
            forceDeliveryDueNow(eventId);
        }

        wireMock.verify(postRequestedFor(urlEqualTo("/bottoken-e2e/sendMessage")));
    }

    private void forceDeliveryDueNow(UUID eventId) {
        jdbcClient.sql("""
                        UPDATE webhook_deliveries SET next_attempt_at = now()
                        WHERE event_id = :eventId AND status = 'pending'
                        """)
                .param("eventId", eventId)
                .update();
    }
}
