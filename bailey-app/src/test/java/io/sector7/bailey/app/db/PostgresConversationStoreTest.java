package io.sector7.bailey.app.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.store.postgres.PostgresConversationStore;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.OptimisticLockException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova a implementacao real de ConversationStore (Postgres via JdbcClient)
 * contra o schema de V1__init_schema.sql, com os mesmos comportamentos
 * ja cobertos pelo FakeConversationStoreTest (bailey-test-support) - a
 * mesma suite de contrato, rodando contra o adaptador real.
 */
@Testcontainers
class PostgresConversationStoreTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private ConversationStore store;

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", "5561999990000", "Ana");

    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        JdbcClient jdbcClient = JdbcClient.create(dataSource);
        store = new PostgresConversationStore(jdbcClient, new ObjectMapper());

        jdbcClient.sql("INSERT INTO bots (id, name) VALUES (:id, :name)")
                .param("id", botId.value())
                .param("name", "Assistente Clinica Sorriso")
                .update();
    }

    @Test
    void findOrCreateContactCreatesOnFirstCallAndReusesOnSecond() {
        Contact first = store.findOrCreateContact(botId, contactRef);
        Contact second = store.findOrCreateContact(botId, contactRef);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(first.externalId()).isEqualTo("5561999990000");
        assertThat(first.optedOut()).isFalse();
    }

    @Test
    void savingAContactPersistsTheOptedOutFlag() {
        Contact contact = store.findOrCreateContact(botId, contactRef);

        store.save(contact.withOptedOut(true));

        assertThat(store.findContactById(contact.id())).hasValueSatisfying(c -> assertThat(c.optedOut()).isTrue());
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void findOrCreateConversationPopulatesConversationIdInMdcForLogCorrelation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);

        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        assertThat(MDC.get("conversationId")).isEqualTo(conversation.id().value().toString());
    }

    @Test
    void findOrCreateConversationCreatesOnFirstCallAndReusesOnSecond() {
        Contact contact = store.findOrCreateContact(botId, contactRef);

        Conversation first = store.findOrCreateConversation(botId, contact, source);
        Conversation second = store.findOrCreateConversation(botId, contact, source);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(first.state()).isEqualTo(ConversationState.BOT_ACTIVE);
        assertThat(first.version()).isEqualTo(0L);
    }

    @Test
    void saveUpdatesStateAndIncrementsVersionWhenVersionMatches() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        Conversation saved = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        assertThat(saved.state()).isEqualTo(ConversationState.HANDOFF_PENDING);
        assertThat(saved.version()).isEqualTo(1L);
        assertThat(store.findConversationById(conversation.id())).contains(saved);
    }

    @Test
    void saveRejectsStaleVersion() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        assertThatThrownBy(() -> store.save(conversation.withState(ConversationState.CLOSED)))
                .isInstanceOf(OptimisticLockException.class);
    }

    @Test
    void appendMessagePersistsTheInboundMessage() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        InboundMessage message = new InboundMessage(
                "msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of());

        store.appendMessage(conversation.id(), message, "trace-1");
        // sem metodo de leitura no contrato ainda (ver IMPLEMENTATION_CHECKLIST.md);
        // a prova aqui e so que a escrita nao lanca (FK/NOT NULL satisfeitos).
    }

    @Test
    void idempotentReplyRoundTripsASimpleTextMessage() {
        OutboundReply reply = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(),
                List.of(new ReplyPart.Text("Atendemos sim!")), null, List.of());

        store.recordIdempotentReply(botId, source, "msg-1", reply);

        assertThat(store.findIdempotentReply(botId, source, "msg-1")).contains(reply);
    }

    @Test
    void idempotentReplyRoundTripsButtonsListMenuTemplateAndMedia() {
        ReplyPart.Buttons buttons = new ReplyPart.Buttons("Escolha", List.of(new ReplyPart.Button("1", "Sim")));
        ReplyPart.ListMenu listMenu = new ReplyPart.ListMenu("Servicos",
                List.of(new ReplyPart.Section("Cabelo", List.of(new ReplyPart.SectionItem("1", "Corte", "30 min")))));
        ReplyPart.Template template = new ReplyPart.Template("confirmacao", "pt_BR", List.of("Ana", "10h"));
        ReplyPart.Media media = new ReplyPart.Media(
                new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null), "legenda");

        OutboundReply reply = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(),
                List.of(buttons, listMenu, template, media), null, List.of());

        store.recordIdempotentReply(botId, source, "msg-2", reply);

        assertThat(store.findIdempotentReply(botId, source, "msg-2")).contains(reply);
    }

    @Test
    void idempotentReplyIsScopedByBotAndSourceKindAndMessageId() {
        OutboundReply reply = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(), List.of(), null, List.of());
        store.recordIdempotentReply(botId, source, "msg-1", reply);

        assertThat(store.findIdempotentReply(botId, new SourceRef("evolution", null, null), "msg-1")).isEmpty();
        assertThat(store.findIdempotentReply(botId, source, "msg-2")).isEmpty();
    }
}
