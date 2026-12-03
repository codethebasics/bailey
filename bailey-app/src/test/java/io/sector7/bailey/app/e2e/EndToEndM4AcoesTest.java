package io.sector7.bailey.app.e2e;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.app.security.ApiKeyHasher;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.audio.transcription.AudioTranscription;
import org.springframework.ai.audio.transcription.AudioTranscriptionResponse;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Entrega do marco M4 (Ações, feature/e2e-m4-acoes): um turno usa uma
 * {@code http-tool} sem confirmação (seção 18) de ponta a ponta pelo
 * STACK REAL (ToolsConfiguration -> AuditingToolPort -> HttpToolPort ->
 * WireMock); outro propõe uma ferramenta sensível (seção 16), o usuário
 * confirma na mensagem seguinte e ela só então executa de verdade -
 * fechando o ciclo de confirmação que motivou todo o marco.
 *
 * <p>LlmPort segue um fake (não {@code TestAiStubsConfiguration}, que
 * devolve sempre a mesma resposta fixa - aqui o roteiro de respostas
 * importa) passando pelo {@code AnthropicLlmPort} real: o fake só imita
 * o {@code ChatModel} do Spring AI, nunca chama um provedor de IA de
 * verdade (AGENTS.md).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import(EndToEndM4AcoesTest.ScriptedAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false"
})
class EndToEndM4AcoesTest {

    private static final String RAW_API_KEY = "chave-e2e-m4";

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

        // Todos os campos de cada http-tool pelo MESMO mecanismo
        // (DynamicPropertyRegistry), nao misturado com @TestPropertySource:
        // combinar os dois pra preencher indices diferentes do mesmo item de
        // uma lista (bailey.bot.tools.http[0].*) nao bind corretamente -
        // "method" chegava null mesmo com a chave presente no outro source
        // (confirmado rodando de verdade; BotConfigurationTest, que usa so
        // propriedades estaticas via ApplicationContextRunner, nao reproduz).
        registry.add("bailey.bot.tools.http[0].name", () -> "consultar_horarios");
        registry.add("bailey.bot.tools.http[0].description", () -> "Consulta horarios disponiveis na agenda.");
        registry.add("bailey.bot.tools.http[0].input-schema", () -> "{\"type\":\"object\"}");
        registry.add("bailey.bot.tools.http[0].method", () -> "POST");
        registry.add("bailey.bot.tools.http[0].requires-confirmation", () -> "false");
        registry.add("bailey.bot.tools.http[0].url", () -> wireMock.baseUrl() + "/horarios");

        registry.add("bailey.bot.tools.http[1].name", () -> "cancelar_consulta");
        registry.add("bailey.bot.tools.http[1].description", () -> "Cancela uma consulta agendada.");
        registry.add("bailey.bot.tools.http[1].input-schema", () -> "{\"type\":\"object\"}");
        registry.add("bailey.bot.tools.http[1].method", () -> "POST");
        registry.add("bailey.bot.tools.http[1].requires-confirmation", () -> "true");
        registry.add("bailey.bot.tools.http[1].url", () -> wireMock.baseUrl() + "/cancelar");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ScriptedChatModel chatModel;

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/horarios"))
                .willReturn(aResponse().withStatus(200).withBody("{\"slots\":[\"10:00\"]}")));
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/cancelar"))
                .willReturn(aResponse().withStatus(200).withBody("{\"cancelled\":true}")));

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
    void aNonSensitiveHttpToolExecutesAutomaticallyAndASensitiveOneOnlyAfterConfirmation() throws Exception {
        // Turno A: http-tool sem confirmacao - o Agent a executa sozinho, dentro do
        // proprio loop (duas chamadas ao LLM: a que propoe e a que ve o resultado).
        chatModel.willRespondWith("""
                {"messages": [], "confidence": 0.6, "handoff": null,
                 "tool_calls": [{"tool_name": "consultar_horarios", "input": "{}"}]}
                """);
        chatModel.willRespondWith("""
                {"messages": [{"text": "Tem horario as 10h."}], "confidence": 0.9, "handoff": null}
                """);

        sendMessage("5561999990000", "msg-a-1", "qual horario tem disponivel?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].text").value("Tem horario as 10h."));

        wireMock.verify(postRequestedFor(urlEqualTo("/horarios")));
        wireMock.verify(0, postRequestedFor(urlEqualTo("/cancelar")));

        // Turno B: ferramenta sensivel - o Agent a propoe mas NAO executa; so depois
        // que o usuario confirma na mensagem seguinte ela executa de verdade.
        chatModel.willRespondWith("""
                {"messages": [{"text": "Posso cancelar sua consulta de quarta?"}], "confidence": 0.7, "handoff": null,
                 "tool_calls": [{"tool_name": "cancelar_consulta", "input": "{}"}]}
                """);

        sendMessage("5561999990001", "msg-b-1", "quero cancelar minha consulta")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].text").value("Posso cancelar sua consulta de quarta?"));

        wireMock.verify(0, postRequestedFor(urlEqualTo("/cancelar")));

        chatModel.willRespondWith("""
                {"messages": [{"text": "Cancelada!"}], "confidence": 0.9, "handoff": null}
                """);

        sendMessage("5561999990001", "msg-b-2", "sim")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].text").value("Cancelada!"));

        wireMock.verify(postRequestedFor(urlEqualTo("/cancelar")));

        long auditedToolCalls = jdbcClient.sql("SELECT count(*) FROM tool_calls").query(Long.class).single();
        assertThat(auditedToolCalls).isEqualTo(2L);
    }

    private org.springframework.test.web.servlet.ResultActions sendMessage(String externalId, String messageId, String text) throws Exception {
        String body = """
                {
                  "bot_id": "exemplo",
                  "contact": {"external_id": "%s", "phone": "%s", "name": "Ana"},
                  "message": {"id": "%s", "type": "text", "text": "%s", "timestamp": "2026-12-03T12:00:00Z"}
                }
                """.formatted(externalId, externalId, messageId, text);

        return mockMvc.perform(post("/v1/messages")
                .header("Authorization", "Bearer " + RAW_API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /** Duble local de ChatModel que devolve respostas na ordem configurada (mesmo papel do ScriptedLlm/StubChatModel ja usados neste projeto). */
    static final class ScriptedChatModel implements ChatModel {
        private final Deque<String> queue = new ArrayDeque<>();

        void willRespondWith(String json) {
            queue.add(json);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            String next = queue.isEmpty()
                    ? "{\"messages\":[{\"text\":\"ok\"}],\"confidence\":0.9,\"handoff\":null}"
                    : queue.poll();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(next))));
        }
    }

    /** Mesmo papel de TestAiStubsConfiguration, com um ChatModel roteirizavel em vez de resposta fixa. */
    @TestConfiguration
    static class ScriptedAiStubsConfiguration {

        @Bean
        ScriptedChatModel anthropicChatModel() {
            return new ScriptedChatModel();
        }

        @Bean
        VectorStore vectorStore() {
            return new InMemoryVectorStore();
        }

        @Bean
        TranscriptionModel transcriptionModel() {
            return prompt -> new AudioTranscriptionResponse(new AudioTranscription("transcricao de teste"));
        }

        private static final class InMemoryVectorStore implements VectorStore {
            private final List<Document> documents = new ArrayList<>();

            @Override
            public void add(List<Document> docs) {
                documents.addAll(docs);
            }

            @Override
            public void delete(List<String> idList) {
                documents.removeIf(doc -> idList.contains(doc.getId()));
            }

            @Override
            public void delete(Filter.Expression filterExpression) {
            }

            @Override
            public List<Document> similaritySearch(SearchRequest request) {
                return List.of();
            }
        }
    }
}
