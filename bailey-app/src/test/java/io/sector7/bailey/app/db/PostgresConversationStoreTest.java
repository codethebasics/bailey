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
import io.sector7.bailey.core.port.HandoffTicket;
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
    private JdbcClient jdbcClient;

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
        jdbcClient = JdbcClient.create(dataSource);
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

        assertThat(store.findPendingInboundMessages(conversation.id())).hasSize(1).first()
                .satisfies(pending -> {
                    assertThat(pending.id()).isEqualTo("msg-1");
                    assertThat(pending.text()).isEqualTo("oi");
                    assertThat(pending.contact().externalId()).isEqualTo(contactRef.externalId());
                    assertThat(pending.source().kind()).isEqualTo(source.kind());
                });
    }

    @Test
    void findPendingInboundMessagesReturnsEverythingBeforeTheFirstMarkOutboundSent() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), new InboundMessage("msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of()), "trace-1");
        store.appendMessage(conversation.id(), new InboundMessage("msg-2", botId, source, contactRef, null,
                MessageType.TEXT, "tudo bem?", null, Instant.parse("2026-11-30T12:00:01Z"), Map.of()), "trace-2");

        assertThat(store.findPendingInboundMessages(conversation.id()))
                .extracting(InboundMessage::id).containsExactly("msg-1", "msg-2");
    }

    @Test
    void markOutboundSentCutsOffMessagesReceivedBeforeIt() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), new InboundMessage("msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of()), "trace-1");

        // last_outbound_at usa now() do proprio Postgres (PostgresConversationStore) -
        // mesma fonte de tempo de created_at, sem risco de skew entre JVM e container.
        store.markOutboundSent(conversation.id());

        store.appendMessage(conversation.id(), new InboundMessage("msg-2", botId, source, contactRef, null,
                MessageType.TEXT, "tudo bem?", null, Instant.parse("2026-11-30T12:00:01Z"), Map.of()), "trace-2");

        assertThat(store.findPendingInboundMessages(conversation.id()))
                .extracting(InboundMessage::id).containsExactly("msg-2");
    }

    @Test
    void findSourceRefReturnsTheSourceOfTheFirstFindOrCreateConversationCall() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        assertThat(store.findSourceRef(conversation.id())).hasValueSatisfying(found -> {
            assertThat(found.kind()).isEqualTo(source.kind());
            assertThat(found.channelAccountId()).isEqualTo(source.channelAccountId());
        });
    }

    @Test
    void findSourceRefIsEmptyWhenUnknown() {
        assertThat(store.findSourceRef(io.sector7.bailey.core.domain.ConversationId.newId())).isEmpty();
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
    void findHandoffTicketIsEmptyWhenNoneWasSaved() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        assertThat(store.findHandoffTicket(conversation.id())).isEmpty();
    }

    @Test
    void savedHandoffTicketCanBeRetrievedByConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        HandoffTicket ticket = new HandoffTicket("ticket-1", botId, conversation.id(), "vendas");

        store.saveHandoffTicket(conversation.id(), ticket);

        assertThat(store.findHandoffTicket(conversation.id())).contains(ticket);
    }

    @Test
    void savingANewHandoffTicketReplacesThePreviousOneForTheSameConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.saveHandoffTicket(conversation.id(), new HandoffTicket("ticket-1", botId, conversation.id(), null));

        HandoffTicket second = new HandoffTicket("ticket-2", botId, conversation.id(), "vendas");
        store.saveHandoffTicket(conversation.id(), second);

        assertThat(store.findHandoffTicket(conversation.id())).contains(second);
    }

    @Test
    void takePendingCallbackUrlIsEmptyWhenNoneWasSaved() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        assertThat(store.takePendingCallbackUrl(conversation.id())).isEmpty();
    }

    @Test
    void savedPendingCallbackUrlCanBeTakenOnceByTheSameConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        store.savePendingCallbackUrl(conversation.id(), "https://n8n.cliente.com/webhook/bailey-callback");

        assertThat(store.takePendingCallbackUrl(conversation.id())).contains("https://n8n.cliente.com/webhook/bailey-callback");
        assertThat(store.takePendingCallbackUrl(conversation.id())).isEmpty();
    }

    @Test
    void takePendingToolCallIsEmptyWhenNoneWasSaved() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        assertThat(store.takePendingToolCall(conversation.id())).isEmpty();
    }

    @Test
    void savedPendingToolCallCanBeTakenOnceByTheSameConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        io.sector7.bailey.core.port.ToolCallRequest call =
                new io.sector7.bailey.core.port.ToolCallRequest("cancelar_consulta", "{\"id\":\"42\"}");

        store.savePendingToolCall(conversation.id(), call);

        assertThat(store.takePendingToolCall(conversation.id())).contains(call);
        assertThat(store.takePendingToolCall(conversation.id())).isEmpty();
    }

    @Test
    void idempotentReplyIsScopedByBotAndSourceKindAndMessageId() {
        OutboundReply reply = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(), List.of(), null, List.of());
        store.recordIdempotentReply(botId, source, "msg-1", reply);

        assertThat(store.findIdempotentReply(botId, new SourceRef("evolution", null, null), "msg-1")).isEmpty();
        assertThat(store.findIdempotentReply(botId, source, "msg-2")).isEmpty();
    }

    @Test
    void countInboundMessagesCountsAllOfThemRegardlessOfMarkOutboundSent() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message("msg-1", "oi"), "trace-1");
        store.markOutboundSent(conversation.id());
        store.appendMessage(conversation.id(), message("msg-2", "de novo"), "trace-2");

        assertThat(store.countInboundMessages(conversation.id())).isEqualTo(2);
    }

    @Test
    void purgeMessagesOlderThanRemovesOnlyExpiredMessagesOfTheGivenBot() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        // appendMessage sempre usa now() do Postgres pro created_at (mesma licao de
        // markOutboundSent) - pra testar o corte por idade, insere direto com um
        // created_at explicito no passado.
        jdbcClient.sql("""
                        INSERT INTO messages (id, conversation_id, direction, type, content, trace_id, created_at)
                        VALUES (:id, :conversationId, 'inbound', 'TEXT', 'mensagem antiga', 'trace-old', :createdAt)
                        """)
                .param("id", java.util.UUID.randomUUID())
                .param("conversationId", conversation.id().value())
                .param("createdAt", java.sql.Timestamp.from(Instant.parse("2026-01-01T12:00:00Z")))
                .update();
        store.appendMessage(conversation.id(), message("msg-new", "mensagem nova"), "trace-new");

        int purged = store.purgeMessagesOlderThan(botId, Instant.parse("2026-06-01T12:00:00Z"));

        assertThat(purged).isEqualTo(1);
        long remaining = jdbcClient.sql("SELECT count(*) FROM messages WHERE conversation_id = :id")
                .param("id", conversation.id().value())
                .query(Long.class).single();
        assertThat(remaining).isEqualTo(1L);
    }

    @Test
    void exportContactDataIsEmptyWhenTheContactDoesNotExist() {
        assertThat(store.exportContactData(new ContactId("nao-existe"))).isEmpty();
    }

    @Test
    void exportContactDataIncludesConversationsAndMessages() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message("msg-1", "oi"), "trace-1");

        io.sector7.bailey.core.domain.ContactDataExport export = store.exportContactData(contact.id()).orElseThrow();

        assertThat(export.contact().id()).isEqualTo(contact.id());
        assertThat(export.conversations()).hasSize(1);
        assertThat(export.conversations().get(0).messages()).hasSize(1);
        assertThat(export.conversations().get(0).messages().get(0).content()).isEqualTo("oi");
        assertThat(export.conversations().get(0).messages().get(0).direction()).isEqualTo("inbound");
    }

    @Test
    void deleteContactDataCascadesToConversationsAndMessages() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message("msg-1", "oi"), "trace-1");

        store.deleteContactData(contact.id());

        assertThat(store.findContactById(contact.id())).isEmpty();
        assertThat(store.findConversationById(conversation.id())).isEmpty();
        long remainingMessages = jdbcClient.sql("SELECT count(*) FROM messages WHERE conversation_id = :id")
                .param("id", conversation.id().value())
                .query(Long.class).single();
        assertThat(remainingMessages).isEqualTo(0L);
    }

    private InboundMessage message(String id, String text) {
        return new InboundMessage(id, botId, source, contactRef, null,
                MessageType.TEXT, text, null, Instant.now(), Map.of());
    }
}
