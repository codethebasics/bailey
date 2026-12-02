package io.sector7.bailey.app.e2e;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.app.TestAiStubsConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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

import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Entrega do marco M2 (feature/e2e-m2-whatsapp): fluxo de FAQ completo de
 * ponta a ponta pelo STACK REAL do canal WhatsApp Cloud API - distinto dos
 * testes anteriores (ChannelWebhookControllerTest, ProcessBufferedTurnEndToEndTest),
 * que usam RecordingChannelPort (canal falso) para provar o pipeline/
 * scheduler. Aqui o canal é o WhatsAppCloudChannelAdapter de verdade:
 * payload oficial da Meta, assinatura HMAC-SHA256 real (X-Hub-Signature-256)
 * e despacho da resposta via POST real ao Graph API (WireMock no lugar do
 * graph.facebook.com - graphBaseUrl é configurável desde
 * feature/adapter-channel-whatsappcloud).
 *
 * <p>LlmPort/VectorStore seguem fakes (TestAiStubsConfiguration,
 * knowledge.strict=false) - AGENTS.md proíbe chamar um provedor de IA real
 * em teste automatizado; o RAG real contra pgvector já tem cobertura
 * própria (PgVectorKnowledgePortTest). O que este teste prova que nenhum
 * outro prova é o canal WhatsApp real de ponta a ponta.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import({TestAiStubsConfiguration.class, EndToEndWhatsAppFaqTest.FaqChatModelConfiguration.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.channels.whatsapp-cloud.enabled=true",
        "bailey.channels.whatsapp-cloud.phone-number-id=123456123",
        "bailey.channels.whatsapp-cloud.access-token=test-access-token",
        "bailey.channels.whatsapp-cloud.app-secret=test-app-secret",
        "bailey.channels.whatsapp-cloud.verify-token=test-verify-token",
        "bailey.channels.whatsapp-cloud.api-version=v21.0",
        "bailey.pipeline.debounce-window=PT1S"
})
class EndToEndWhatsAppFaqTest {

    private static final String APP_SECRET = "test-app-secret";

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static WireMockServer graphApi;

    @BeforeAll
    static void startGraphApi() {
        graphApi = new WireMockServer(0);
        graphApi.start();
    }

    @AfterAll
    static void stopGraphApi() {
        graphApi.stop();
    }

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("bailey.channels.whatsapp-cloud.graph-base-url", () -> graphApi.baseUrl());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void setUp() {
        graphApi.resetAll();
        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();
    }

    @Test
    void aFaqQuestionArrivingAsARealWhatsAppWebhookIsAnsweredBackThroughTheRealGraphApiCall() throws Exception {
        graphApi.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/v21.0/123456123/messages"))
                .withHeader("Authorization", equalTo("Bearer test-access-token"))
                .withRequestBody(equalToJson("""
                        {
                          "messaging_product": "whatsapp",
                          "recipient_type": "individual",
                          "to": "16315551234",
                          "type": "text",
                          "text": { "body": "Atendemos sim, das 8h às 12h." }
                        }
                        """))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                { "messages": [ { "id": "wamid.FAQ-REPLY-1" } ] }
                                """)));

        byte[] body = WEBHOOK_PAYLOAD.getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/channels/whatsapp-cloud/123456123/webhook")
                        .header("X-Hub-Signature-256", sign(body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        // a pergunta cai em PolicyDecision.Continue -> vai para o Buffer/Scheduler
        // real (bufferingEnabled=true, feature/pipeline-buffer-scheduler-real) - a
        // resposta so sai depois da janela de debounce, nao dentro do perform() acima.
        awaitUntil(() -> !graphApi.findAll(com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor(
                urlEqualTo("/v21.0/123456123/messages"))).isEmpty(), java.time.Duration.ofSeconds(15));

        graphApi.verify(1, postRequestedFor(urlEqualTo("/v21.0/123456123/messages")));

        long persistedMessages = jdbcClient.sql(
                        "SELECT count(*) FROM messages WHERE external_id = 'wamid.FAQ-QUESTION-1'")
                .query(Long.class).single();
        org.assertj.core.api.Assertions.assertThat(persistedMessages).isEqualTo(1L);
    }

    @Test
    void anInvalidSignatureIsRejectedBeforeTouchingThePipeline() throws Exception {
        byte[] body = WEBHOOK_PAYLOAD.getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/channels/whatsapp-cloud/123456123/webhook")
                        .header("X-Hub-Signature-256", "sha256=" + "00".repeat(32))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        graphApi.verify(0, postRequestedFor(urlEqualTo("/v21.0/123456123/messages")));
    }

    private static void awaitUntil(java.util.function.BooleanSupplier condition, java.time.Duration timeout) throws InterruptedException {
        java.time.Instant deadline = java.time.Instant.now().plus(timeout);
        while (java.time.Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Condicao nao satisfeita apos " + timeout);
    }

    private static String sign(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static final String WEBHOOK_PAYLOAD = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "WHATSAPP_BUSINESS_ACCOUNT_ID",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": { "display_phone_number": "16505551111", "phone_number_id": "123456123" },
                        "contacts": [ { "profile": { "name": "Ana" }, "wa_id": "16315551234" } ],
                        "messages": [
                          {
                            "from": "16315551234",
                            "id": "wamid.FAQ-QUESTION-1",
                            "timestamp": "1764590400",
                            "text": { "body": "vocês atendem sábado?" },
                            "type": "text"
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

    /**
     * Sobrescreve o ChatModel fake de TestAiStubsConfiguration (que sempre
     * responde "ok") por uma resposta de FAQ mais realista - o foco deste
     * teste é provar o canal WhatsApp real, não o conteudo gerado pelo LLM.
     */
    @TestConfiguration
    static class FaqChatModelConfiguration {

        @Bean
        @Primary
        ChatModel faqChatModel() {
            return prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage(
                    "{\"messages\":[{\"text\":\"Atendemos sim, das 8h às 12h.\"}],\"confidence\":0.95,\"handoff\":null}"))));
        }
    }
}
