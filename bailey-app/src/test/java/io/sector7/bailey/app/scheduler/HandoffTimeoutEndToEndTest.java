package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.DispatchRequest;
import io.sector7.bailey.core.pipeline.Dispatcher;
import io.sector7.bailey.core.port.ConversationStore;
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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova a liberacao automatica de um transbordo sem atendente de ponta a
 * ponta (feature/channel-handoff-api): HandoffTimeout agenda o job via o
 * Scheduler real (SchedulerConfiguration), e ReleaseHandoffTimeoutHandler
 * libera a conversa de volta pro bot quando ele dispara - nao uma chamada
 * direta ao handler, como em ReleaseHandoffTimeoutHandlerTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "bailey.bot.knowledge.strict=false",
        "bailey.pipeline.handoff-timeout=PT1S"
})
class HandoffTimeoutEndToEndTest {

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
    private static final SourceRef SOURCE = new SourceRef("http", null, "n8n-exec-1");
    private static final ContactRef CONTACT_REF = new ContactRef("5561999990000", "5561999990000", "Ana");

    @Autowired
    private Dispatcher dispatcher;

    @Autowired
    private ConversationStore conversationStore;

    @Autowired
    private JdbcClient jdbcClient;

    private Conversation conversation;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('exemplo', 'Bot de exemplo') ON CONFLICT (id) DO NOTHING")
                .update();

        Contact contact = conversationStore.findOrCreateContact(BOT_ID, CONTACT_REF);
        conversation = conversationStore.findOrCreateConversation(BOT_ID, contact, SOURCE);
    }

    @Test
    void aHandoffWithNoAttendantIsAutomaticallyReleasedBackToTheBotAfterTheTimeout() throws Exception {
        HandoffDecision handoff = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);
        dispatcher.dispatch(DispatchRequest.builder()
                .botId(BOT_ID)
                .source(SOURCE)
                .messageId("msg-e2e-1")
                .conversation(conversation)
                .contact(CONTACT_REF)
                .recentMessages(List.of())
                .messages(List.of(new ReplyPart.Text("Vou te transferir para um atendente, so um momento.")))
                .handoff(handoff)
                .build());

        assertThat(conversationStore.findConversationById(conversation.id())).hasValueSatisfying(
                c -> assertThat(c.state()).isEqualTo(ConversationState.HANDOFF_PENDING));

        awaitUntil(() -> conversationStore.findConversationById(conversation.id())
                .map(c -> c.state() == ConversationState.BOT_ACTIVE)
                .orElse(false), Duration.ofSeconds(20));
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
