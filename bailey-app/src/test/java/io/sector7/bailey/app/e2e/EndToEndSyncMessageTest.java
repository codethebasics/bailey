package io.sector7.bailey.app.e2e;

import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.app.security.ApiKeyHasher;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o modo cerebro sincrono (M1) de ponta a ponta, per "Tags de
 * entrega" em IMPLEMENTATION_CHECKLIST.md: POST /v1/messages real,
 * passando pela cadeia real do Spring Security (chave de verdade lida de
 * um Postgres real), pelo pipeline real (Ingest -> Policies -> Agent ->
 * Guardrails -> Dispatcher) e persistindo num Postgres real
 * (Testcontainers, migrado pela autoconfiguracao real do Flyway - nao uma
 * chamada manual, ver feature/infra-docker-validation). So LlmPort/
 * KnowledgePort sao fakes (TestAiStubsConfiguration) - nunca chama um
 * provedor de IA real (AGENTS.md regra "-Plive").
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        // o fake do ChatModel so responde quando o Agent de fato chama o LLM; em modo
        // estrito, sem evidencia de KB (o fake de VectorStore e sempre vazio), o core
        // desvia para handoff antes de chamar o LlmPort - aqui o objetivo e provar a
        // resposta direta do nucleo.
        "bailey.bot.knowledge.strict=false"
})
class EndToEndSyncMessageTest {

    private static final String RAW_API_KEY = "chave-e2e-m1";

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // application.yml de teste aponta para o driver do H2 por padrao.
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void seedBotAndApiKey() {
        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();
        jdbcClient.sql("""
                        INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids)
                        VALUES (:id, 'chave-e2e', :hash, ARRAY['messages:write'], ARRAY['exemplo'])
                        ON CONFLICT (key_hash) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("hash", ApiKeyHasher.hash(RAW_API_KEY))
                .update();
    }

    @Test
    void syncMessageGetsARealReplyFromTheCoreThroughTheWholeRealStack() throws Exception {
        String body = """
                {
                  "bot_id": "exemplo",
                  "contact": {"external_id": "5561999990000", "phone": "5561999990000", "name": "Ana"},
                  "message": {"id": "msg-e2e-1", "type": "text", "text": "oi", "timestamp": "2026-11-30T12:00:00Z"}
                }
                """;

        mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer " + RAW_API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").exists())
                .andExpect(jsonPath("$.messages[0].type").value("text"))
                .andExpect(jsonPath("$.messages[0].text").value("ok"))
                .andExpect(jsonPath("$.handoff").doesNotExist());

        long persistedMessages = jdbcClient.sql(
                        "SELECT count(*) FROM messages WHERE external_id = 'msg-e2e-1'")
                .query(Long.class).single();
        assertThat(persistedMessages).isEqualTo(1L);
    }

    @Test
    void resendingTheSameMessageIdReturnsTheIdempotentReplyInsteadOfProcessingTwice() throws Exception {
        String body = """
                {
                  "bot_id": "exemplo",
                  "contact": {"external_id": "5561999990001", "phone": "5561999990001", "name": "Bia"},
                  "message": {"id": "msg-e2e-2", "type": "text", "text": "oi de novo", "timestamp": "2026-11-30T12:00:00Z"}
                }
                """;

        String firstResponse = mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer " + RAW_API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String secondResponse = mockMvc.perform(post("/v1/messages")
                        .header("Authorization", "Bearer " + RAW_API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(secondResponse).isEqualTo(firstResponse);

        long persistedMessages = jdbcClient.sql(
                        "SELECT count(*) FROM messages WHERE external_id = 'msg-e2e-2'")
                .query(Long.class).single();
        assertThat(persistedMessages).isEqualTo(1L);
    }
}
