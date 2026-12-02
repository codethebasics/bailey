package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.app.web.RecordingChannelPort;
import io.sector7.bailey.app.web.TestChannelStubConfiguration;
import io.sector7.bailey.core.domain.ReplyPart;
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
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o debounce de verdade de ponta a ponta (ARCHITECTURE.md secao 6.2,
 * feature/pipeline-buffer-scheduler-real): duas mensagens rapidas (sem
 * decisao deterministica de Politicas - caem em Continue) nao geram
 * resposta na hora; o Scheduler real (SchedulerConfiguration) dispara
 * ProcessBufferedTurnHandler depois da janela de debounce, combinando as
 * duas em um unico turno e despachando UMA resposta via ChannelPort.send().
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import({TestAiStubsConfiguration.class, TestChannelStubConfiguration.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.pipeline.debounce-window=PT1S"
})
class ProcessBufferedTurnEndToEndTest {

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
    private RecordingChannelPort recordingChannelPort;

    @BeforeEach
    void setUp() {
        recordingChannelPort.reset();
        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();
    }

    @Test
    void twoQuickMessagesAreCombinedIntoOneReplyAfterTheDebounceWindow() throws Exception {
        sendWebhook("msg-e2e-1", "oi");
        sendWebhook("msg-e2e-2", "tudo bem?");

        // bufferingEnabled=true e nenhuma das duas cai em decisao deterministica de
        // Politicas (texto neutro, sem keyword) - nada e despachado na hora.
        assertThat(recordingChannelPort.sendCalls()).isEmpty();

        awaitUntil(() -> !recordingChannelPort.sendCalls().isEmpty(), Duration.ofSeconds(15));

        assertThat(recordingChannelPort.sendCalls()).hasSize(1);
        RecordingChannelPort.SendCall call = recordingChannelPort.sendCalls().get(0);
        assertThat(call.to().externalId()).isEqualTo("5561999990000");
        assertThat(call.parts()).containsExactly(new ReplyPart.Text("ok"));
    }

    private void sendWebhook(String id, String text) throws Exception {
        String body = """
                {"id":"%s","externalId":"5561999990000","phone":"5561999990000","name":"Ana","text":"%s","timestampEpoch":1764590400}
                """.formatted(id, text);

        mockMvc.perform(post("/channels/fake-push/fake-account/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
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
