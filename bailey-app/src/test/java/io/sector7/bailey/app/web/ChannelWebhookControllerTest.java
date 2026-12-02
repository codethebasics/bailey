package io.sector7.bailey.app.web;

import io.sector7.bailey.app.TestAiStubsConfiguration;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o endpoint de canal (push) de ponta a ponta: webhook real ->
 * ChannelPort.verifyWebhook/parseWebhook -> pipeline real -> dispatch via
 * ChannelPort.send() - distinto de /v1/messages (modo cerebro, sincrono,
 * ver EndToEndSyncMessageTest). Usa RecordingChannelPort (TestChannelStubConfiguration)
 * no lugar de um WhatsAppCloudChannelAdapter de verdade - ainda nao ha
 * credenciais compostas (feature/channel-config-whatsappcloud).
 *
 * <p>bufferingEnabled=true desde feature/pipeline-buffer-scheduler-real -
 * a mensagem de teste usa uma palavra-chave de transbordo de proposito
 * (decisao deterministica de Politicas, despachada na hora) para nao
 * depender do Scheduler assincrono aqui; o debounce de verdade tem seu
 * proprio teste dedicado (ProcessBufferedTurnEndToEndTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@Import({TestAiStubsConfiguration.class, TestChannelStubConfiguration.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.bot.handoff-keywords[0]=atendente"
})
class ChannelWebhookControllerTest {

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
    void aValidWebhookIsProcessedByTheRealPipelineAndTheReplyIsDispatchedBack() throws Exception {
        String body = """
                {"id":"msg-webhook-1","externalId":"5561999990000","phone":"5561999990000","name":"Ana","text":"quero falar com atendente","timestampEpoch":1764590400}
                """;

        mockMvc.perform(post("/channels/fake-push/fake-account/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        assertThat(recordingChannelPort.sendCalls()).hasSize(1);
        RecordingChannelPort.SendCall call = recordingChannelPort.sendCalls().get(0);
        assertThat(call.to().externalId()).isEqualTo("5561999990000");
        assertThat(call.parts()).hasSize(1);
        assertThat(((io.sector7.bailey.core.domain.ReplyPart.Text) call.parts().get(0)).text())
                .isEqualTo("Vou te transferir para um atendente, só um momento.");
    }

    @Test
    void anUnknownChannelKindIsNotFound() throws Exception {
        mockMvc.perform(post("/channels/nao-existe/fake-account/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anInvalidSignatureIsRejectedWithoutTouchingThePipeline() throws Exception {
        recordingChannelPort.verifyWebhookWillReturn(false);
        String body = """
                {"id":"msg-webhook-2","externalId":"5561999990000","phone":"5561999990000","name":"Ana","text":"oi","timestampEpoch":1764590400}
                """;

        mockMvc.perform(post("/channels/fake-push/fake-account/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        assertThat(recordingChannelPort.sendCalls()).isEmpty();
    }
}
