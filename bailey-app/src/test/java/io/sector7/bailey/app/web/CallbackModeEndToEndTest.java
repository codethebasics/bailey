package io.sector7.bailey.app.web;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.app.security.ApiKeyHasher;
import org.junit.jupiter.api.AfterEach;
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

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o modo callback de /v1/messages de ponta a ponta
 * (feature/channel-brain-callback-mode): 202 imediato, pipeline real
 * (HandleInboundMessage/Dispatcher reais, Postgres real) roda depois e
 * entrega a resposta assinada pro callback_url - nao uma chamada direta a
 * CallbackNotifier.deliverAsync como em CallbackNotifierTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.bot.handoff-keywords[0]=atendente",
        "bailey.channel.callback.secret=segredo-e2e"
})
class CallbackModeEndToEndTest {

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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private DataSource dataSource;

    private WireMockServer wireMock;
    private static final String RAW_API_KEY = "chave-e2e-callback";

    @BeforeEach
    void setUp() throws Exception {
        wireMock = new WireMockServer(0);
        wireMock.start();
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/callback"))
                .willReturn(aResponse().withStatus(200)));

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement insertKey = conn.prepareStatement(
                     "INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids) VALUES (?, 'chave-e2e', ?, ?, ?)")) {
            insertKey.setObject(1, UUID.randomUUID());
            insertKey.setString(2, ApiKeyHasher.hash(RAW_API_KEY));
            insertKey.setArray(3, conn.createArrayOf("text", new String[] {"messages:write"}));
            insertKey.setArray(4, conn.createArrayOf("text", new String[] {"exemplo"}));
            insertKey.executeUpdate();
        }
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void aCallbackRequestIsAcceptedImmediatelyAndDeliveredLaterWithTheRealPipelineResult() throws Exception {
        String body = """
                {
                  "bot_id": "exemplo",
                  "reply_mode": "callback",
                  "callback_url": "%s/callback",
                  "contact": { "external_id": "5561999990000", "name": "Ana" },
                  "message": { "id": "msg-cb-e2e-1", "type": "text", "text": "quero falar com atendente", "timestamp": "%s" }
                }
                """.formatted(wireMock.baseUrl(), Instant.now());

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer " + RAW_API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"));

        awaitUntil(() -> !wireMock.findAll(postRequestedFor(urlEqualTo("/callback"))).isEmpty(), Duration.ofSeconds(15));

        wireMock.verify(postRequestedFor(urlEqualTo("/callback"))
                .withHeader("X-Bailey-Event-Id", com.github.tomakehurst.wiremock.client.WireMock.equalTo("msg-cb-e2e-1"))
                .withRequestBody(matchingJsonPath("$.handoff.reason", com.github.tomakehurst.wiremock.client.WireMock.equalTo("USER_REQUEST"))));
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
