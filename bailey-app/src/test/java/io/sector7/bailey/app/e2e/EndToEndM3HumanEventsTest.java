package io.sector7.bailey.app.e2e;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.core.domain.BotId;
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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Entrega do marco M3 (feature/e2e-m3-humano-eventos): um único pedido de
 * transbordo por palavra-chave, de ponta a ponta pelo STACK REAL,
 * amarrando as três peças do marco que até aqui só tinham testes
 * isolados entre si:
 *
 * <ol>
 *   <li>Transbordo real: a palavra-chave "atendente" decide
 *   {@code RequestHandoff} de verdade (Policies), o {@code Dispatcher}
 *   transiciona pra {@code HANDOFF_PENDING} e entrega via
 *   {@code WebhookHandoffPort} real (não {@code LoggingHandoffPort}).</li>
 *   <li>Evento de outbox entregue: {@code handoff.requested} (gravado
 *   pelo {@code Dispatcher} na mesma transação) é recolhido pelo
 *   {@code WebhookDeliveryJob} real (Scheduler, não uma chamada direta a
 *   {@code job.run()}) e entregue assinado a uma {@code webhook_subscription}
 *   cadastrada de verdade.</li>
 *   <li>{@code reply_mode: callback}: a chamada original a
 *   {@code POST /v1/messages} nem espera nada disso - recebe {@code 202}
 *   na hora, e só depois o {@code CallbackNotifier} entrega a resposta
 *   final (com o {@code handoff} já decidido) assinada pro
 *   {@code callback_url}.</li>
 * </ol>
 *
 * <p>LlmPort/VectorStore seguem fakes (TestAiStubsConfiguration,
 * knowledge.strict=false) - a palavra-chave de transbordo é decidida
 * antes do Agente ser chamado, então o conteúdo gerado pelo LLM não
 * importa aqui.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.bot.handoff-keywords[0]=atendente",
        "bailey.handoff.adapter=webhook",
        "bailey.handoff.webhook.secret=segredo-handoff-e2e",
        "bailey.channel.callback.secret=segredo-callback-e2e"
})
class EndToEndM3HumanEventsTest {

    private static final String RAW_API_KEY = "chave-e2e-m3";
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
        registry.add("bailey.handoff.webhook.url", () -> wireMock.baseUrl() + "/handoff");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private WebhookSubscriptionRepository webhookSubscriptionRepository;

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/handoff"))
                .willReturn(aResponse().withStatus(200)));
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/events"))
                .willReturn(aResponse().withStatus(200)));
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/callback"))
                .willReturn(aResponse().withStatus(200)));

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();
        jdbcClient.sql("""
                        INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids)
                        VALUES (:id, 'chave-e2e', :hash, ARRAY['messages:write'], ARRAY['exemplo'])
                        ON CONFLICT (key_hash) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("hash", io.sector7.bailey.app.security.ApiKeyHasher.hash(RAW_API_KEY))
                .update();

        webhookSubscriptionRepository.create(
                BOT_ID, wireMock.baseUrl() + "/events", "segredo-events-e2e", List.of("handoff.requested"));
    }

    @Test
    void aHandoffKeywordTriggersRealHandoffDeliveryEventWebhookDeliveryAndCallbackDelivery() throws Exception {
        String body = """
                {
                  "bot_id": "exemplo",
                  "reply_mode": "callback",
                  "callback_url": "%s/callback",
                  "contact": {"external_id": "5561999990000", "phone": "5561999990000", "name": "Ana"},
                  "message": {"id": "msg-e2e-m3-1", "type": "text", "text": "quero falar com atendente", "timestamp": "2026-12-02T12:00:00Z"}
                }
                """.formatted(wireMock.baseUrl());

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer " + RAW_API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"));

        // 1. transbordo real entregue via WebhookHandoffPort (sincrono, dentro do
        // processamento do callback - deve aparecer rapido).
        awaitUntil(() -> !wireMock.findAll(postRequestedFor(urlEqualTo("/handoff"))).isEmpty(), Duration.ofSeconds(10));
        wireMock.verify(postRequestedFor(urlEqualTo("/handoff"))
                .withRequestBody(matchingJsonPath("$.reason", com.github.tomakehurst.wiremock.client.WireMock.equalTo("USER_REQUEST"))));

        // 2. evento handoff.requested do outbox, entregue pelo WebhookDeliveryJob real
        // (Scheduler, RecurringTask webhook_delivery) pra webhook_subscription cadastrada.
        awaitUntil(() -> !wireMock.findAll(postRequestedFor(urlEqualTo("/events"))).isEmpty(), Duration.ofSeconds(15));
        wireMock.verify(postRequestedFor(urlEqualTo("/events"))
                .withRequestBody(matchingJsonPath("$.type", com.github.tomakehurst.wiremock.client.WireMock.equalTo("handoff.requested"))));

        // 3. resposta final do reply_mode=callback, com o handoff ja decidido.
        awaitUntil(() -> !wireMock.findAll(postRequestedFor(urlEqualTo("/callback"))).isEmpty(), Duration.ofSeconds(10));
        wireMock.verify(postRequestedFor(urlEqualTo("/callback"))
                .withRequestBody(matchingJsonPath("$.handoff.reason", com.github.tomakehurst.wiremock.client.WireMock.equalTo("USER_REQUEST"))));

        String state = jdbcClient.sql("""
                        SELECT c.state FROM conversations c JOIN contacts ct ON ct.id = c.contact_id
                        WHERE ct.external_id = '5561999990000'
                        """)
                .query(String.class).single();
        assertThat(state).isEqualTo("HANDOFF_PENDING");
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
