package io.sector7.bailey.adapters.store.postgres;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.OptimisticLockException;
import io.sector7.bailey.core.port.ToolCallRequest;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * ConversationStore sobre Postgres (JdbcClient), contra o schema de
 * V1__init_schema.sql (bailey-app). SQL explicito, sem JPA, conforme
 * AGENTS.md ("JdbcClient / Spring Data JDBC").
 */
public final class PostgresConversationStore implements ConversationStore {

    private final JdbcClient jdbcClient;
    private final OutboundReplyJsonCodec codec;

    public PostgresConversationStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.codec = new OutboundReplyJsonCodec(Objects.requireNonNull(objectMapper, "objectMapper"));
    }

    @Override
    public Optional<OutboundReply> findIdempotentReply(BotId botId, SourceRef source, String messageId) {
        return jdbcClient.sql("""
                        SELECT response::text AS response FROM idempotency_keys
                        WHERE bot_id = :botId AND source_kind = :sourceKind AND message_id = :messageId
                        """)
                .param("botId", botId.value())
                .param("sourceKind", source.kind())
                .param("messageId", messageId)
                .query(String.class)
                .optional()
                .map(codec::decode);
    }

    @Override
    public void recordIdempotentReply(BotId botId, SourceRef source, String messageId, OutboundReply reply) {
        jdbcClient.sql("""
                        INSERT INTO idempotency_keys (bot_id, source_kind, message_id, response)
                        VALUES (:botId, :sourceKind, :messageId, :response::jsonb)
                        ON CONFLICT (bot_id, source_kind, message_id) DO NOTHING
                        """)
                .param("botId", botId.value())
                .param("sourceKind", source.kind())
                .param("messageId", messageId)
                .param("response", codec.encode(reply))
                .update();
    }

    @Override
    public Contact findOrCreateContact(BotId botId, ContactRef contactRef) {
        jdbcClient.sql("""
                        INSERT INTO contacts (id, external_id, phone, name, opted_out)
                        VALUES (:id, :externalId, :phone, :name, false)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", contactRef.externalId())
                .param("externalId", contactRef.externalId())
                .param("phone", contactRef.phone())
                .param("name", contactRef.name())
                .update();

        return jdbcClient.sql("SELECT id, external_id, phone, name, opted_out FROM contacts WHERE id = :id")
                .param("id", contactRef.externalId())
                .query(PostgresConversationStore::mapContact)
                .single();
    }

    @Override
    public Optional<Contact> findContactById(ContactId id) {
        return jdbcClient.sql("SELECT id, external_id, phone, name, opted_out FROM contacts WHERE id = :id")
                .param("id", id.value())
                .query(PostgresConversationStore::mapContact)
                .optional();
    }

    @Override
    public Contact save(Contact contact) {
        jdbcClient.sql("""
                        INSERT INTO contacts (id, external_id, phone, name, opted_out)
                        VALUES (:id, :externalId, :phone, :name, :optedOut)
                        ON CONFLICT (id) DO UPDATE SET
                            external_id = EXCLUDED.external_id,
                            phone = EXCLUDED.phone,
                            name = EXCLUDED.name,
                            opted_out = EXCLUDED.opted_out,
                            updated_at = now()
                        """)
                .param("id", contact.id().value())
                .param("externalId", contact.externalId())
                .param("phone", contact.phone())
                .param("name", contact.name())
                .param("optedOut", contact.optedOut())
                .update();
        return contact;
    }

    @Override
    public Conversation findOrCreateConversation(BotId botId, Contact contact, SourceRef source) {
        jdbcClient.sql("""
                        INSERT INTO conversations (id, bot_id, contact_id, state, source_kind, channel_account_id)
                        VALUES (:id, :botId, :contactId, :state, :sourceKind, :channelAccountId)
                        ON CONFLICT (bot_id, contact_id) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("botId", botId.value())
                .param("contactId", contact.id().value())
                .param("state", ConversationState.BOT_ACTIVE.name())
                .param("sourceKind", source.kind())
                .param("channelAccountId", source.channelAccountId())
                .update();

        Conversation conversation = jdbcClient.sql("""
                        SELECT id, bot_id, contact_id, state, version, summary, assigned_department
                        FROM conversations WHERE bot_id = :botId AND contact_id = :contactId
                        """)
                .param("botId", botId.value())
                .param("contactId", contact.id().value())
                .query(PostgresConversationStore::mapConversation)
                .single();

        // mais cedo possivel no pipeline em que a conversa e conhecida - correlaciona os logs
        // emitidos depois disso na mesma requisicao (feature/observability-logging).
        MDC.put("conversationId", conversation.id().value().toString());
        return conversation;
    }

    @Override
    public Optional<Conversation> findConversationById(ConversationId id) {
        return jdbcClient.sql("""
                        SELECT id, bot_id, contact_id, state, version, summary, assigned_department
                        FROM conversations WHERE id = :id
                        """)
                .param("id", id.value())
                .query(PostgresConversationStore::mapConversation)
                .optional();
    }

    @Override
    public Conversation save(Conversation conversation) {
        int updated = jdbcClient.sql("""
                        UPDATE conversations
                        SET state = :state, version = version + 1, summary = :summary,
                            assigned_department = :assignedDepartment, updated_at = now()
                        WHERE id = :id AND version = :expectedVersion
                        """)
                .param("state", conversation.state().name())
                .param("summary", conversation.summary())
                .param("assignedDepartment", conversation.assignedDepartment())
                .param("id", conversation.id().value())
                .param("expectedVersion", conversation.version())
                .update();

        if (updated == 0) {
            throw new OptimisticLockException("Versao desatualizada para " + conversation.id());
        }

        return new Conversation(conversation.id(), conversation.botId(), conversation.contactId(),
                conversation.state(), conversation.version() + 1, conversation.summary(), conversation.assignedDepartment());
    }

    @Override
    public void appendMessage(ConversationId conversationId, InboundMessage message, String traceId) {
        MediaRef media = message.media();
        jdbcClient.sql("""
                        INSERT INTO messages (id, conversation_id, direction, type, content, media_url, media_mime_type, external_id, trace_id)
                        VALUES (:id, :conversationId, 'inbound', :type, :content, :mediaUrl, :mediaMimeType, :externalId, :traceId)
                        """)
                .param("id", UUID.randomUUID())
                .param("conversationId", conversationId.value())
                .param("type", message.type().name())
                .param("content", message.text())
                .param("mediaUrl", media != null && media.url() != null ? media.url().toString() : null)
                .param("mediaMimeType", media != null ? media.mimeType() : null)
                .param("externalId", message.id())
                .param("traceId", traceId)
                .update();
    }

    @Override
    public List<InboundMessage> findPendingInboundMessages(ConversationId conversationId) {
        return jdbcClient.sql("""
                        SELECT m.type, m.content, m.media_url, m.media_mime_type, m.external_id, m.created_at,
                               c.bot_id, c.source_kind, c.channel_account_id,
                               ct.external_id AS contact_external_id, ct.phone AS contact_phone, ct.name AS contact_name
                        FROM messages m
                        JOIN conversations c ON c.id = m.conversation_id
                        JOIN contacts ct ON ct.id = c.contact_id
                        WHERE m.conversation_id = :conversationId
                          AND m.direction = 'inbound'
                          AND m.created_at > COALESCE(c.last_outbound_at, '-infinity'::timestamptz)
                        ORDER BY m.created_at ASC
                        """)
                .param("conversationId", conversationId.value())
                .query((rs, rowNum) -> mapPendingMessage(rs, conversationId))
                .list();
    }

    /**
     * {@code now()} do proprio Postgres, nunca um Instant vindo da
     * aplicacao: created_at das mensagens (comparado em
     * findPendingInboundMessages) tambem vem de {@code now()} do banco
     * via DEFAULT - confirmado rodando de verdade que misturar as duas
     * fontes de tempo (relogio da JVM vs. relogio do container Postgres)
     * e sujeito a skew real entre host e container (Docker
     * Desktop/WSL2 depois de hibernacao chegou a ter ~19s de diferenca
     * nesta maquina), tornando o corte de mensagens pendentes incorreto.
     */
    @Override
    public void markOutboundSent(ConversationId conversationId) {
        jdbcClient.sql("UPDATE conversations SET last_outbound_at = now() WHERE id = :id")
                .param("id", conversationId.value())
                .update();
    }

    @Override
    public Optional<SourceRef> findSourceRef(ConversationId conversationId) {
        return jdbcClient.sql("SELECT source_kind, channel_account_id FROM conversations WHERE id = :id")
                .param("id", conversationId.value())
                .query((rs, rowNum) -> new SourceRef(rs.getString("source_kind"), rs.getString("channel_account_id"), null))
                .optional();
    }

    @Override
    public void saveHandoffTicket(ConversationId conversationId, HandoffTicket ticket) {
        jdbcClient.sql("""
                        INSERT INTO handoffs (conversation_id, ticket_id, bot_id, department)
                        VALUES (:conversationId, :ticketId, :botId, :department)
                        ON CONFLICT (conversation_id) DO UPDATE SET
                            ticket_id = EXCLUDED.ticket_id,
                            bot_id = EXCLUDED.bot_id,
                            department = EXCLUDED.department,
                            updated_at = now()
                        """)
                .param("conversationId", conversationId.value())
                .param("ticketId", ticket.id())
                .param("botId", ticket.botId().value())
                .param("department", ticket.department())
                .update();
    }

    @Override
    public Optional<HandoffTicket> findHandoffTicket(ConversationId conversationId) {
        return jdbcClient.sql("SELECT ticket_id, bot_id, department FROM handoffs WHERE conversation_id = :conversationId")
                .param("conversationId", conversationId.value())
                .query((rs, rowNum) -> new HandoffTicket(
                        rs.getString("ticket_id"), new BotId(rs.getString("bot_id")), conversationId, rs.getString("department")))
                .optional();
    }

    @Override
    public void savePendingCallbackUrl(ConversationId conversationId, String callbackUrl) {
        jdbcClient.sql("UPDATE conversations SET pending_callback_url = :callbackUrl WHERE id = :id")
                .param("callbackUrl", callbackUrl)
                .param("id", conversationId.value())
                .update();
    }

    @Override
    public Optional<String> takePendingCallbackUrl(ConversationId conversationId) {
        Optional<String> callbackUrl = jdbcClient.sql("SELECT pending_callback_url FROM conversations WHERE id = :id")
                .param("id", conversationId.value())
                .query(String.class)
                .optional();
        if (callbackUrl.isPresent()) {
            jdbcClient.sql("UPDATE conversations SET pending_callback_url = NULL WHERE id = :id")
                    .param("id", conversationId.value())
                    .update();
        }
        return callbackUrl;
    }

    @Override
    public void savePendingToolCall(ConversationId conversationId, ToolCallRequest call) {
        jdbcClient.sql("UPDATE conversations SET pending_tool_name = :name, pending_tool_input = :input WHERE id = :id")
                .param("name", call.toolName())
                .param("input", call.inputJson())
                .param("id", conversationId.value())
                .update();
    }

    @Override
    public Optional<ToolCallRequest> takePendingToolCall(ConversationId conversationId) {
        Optional<ToolCallRequest> pending = jdbcClient
                .sql("SELECT pending_tool_name, pending_tool_input FROM conversations WHERE id = :id AND pending_tool_name IS NOT NULL")
                .param("id", conversationId.value())
                .query((rs, rowNum) -> new ToolCallRequest(rs.getString("pending_tool_name"), rs.getString("pending_tool_input")))
                .optional();
        if (pending.isPresent()) {
            jdbcClient.sql("UPDATE conversations SET pending_tool_name = NULL, pending_tool_input = NULL WHERE id = :id")
                    .param("id", conversationId.value())
                    .update();
        }
        return pending;
    }

    @Override
    public int countInboundMessages(ConversationId conversationId) {
        return jdbcClient.sql("SELECT count(*) FROM messages WHERE conversation_id = :id AND direction = 'inbound'")
                .param("id", conversationId.value())
                .query(Integer.class)
                .single();
    }

    /**
     * {@code cutoff} vira {@link Timestamp} explicito, não um
     * {@code java.time.Instant} direto - o driver JDBC do Postgres não
     * infere o tipo SQL de um {@code Instant} puro (confirmado rodando
     * de verdade). Diferente de {@link #markOutboundSent}, aqui não é
     * um problema misturar o relógio da aplicação com o do banco: a
     * janela de retenção é medida em dias, não seria afetada por um
     * desvio de relógio de segundos.
     */
    @Override
    public int purgeMessagesOlderThan(BotId botId, Instant cutoff) {
        return jdbcClient.sql("""
                        DELETE FROM messages
                        WHERE created_at < :cutoff
                          AND conversation_id IN (SELECT id FROM conversations WHERE bot_id = :botId)
                        """)
                .param("cutoff", Timestamp.from(cutoff))
                .param("botId", botId.value())
                .update();
    }

    @Override
    public Optional<ContactDataExport> exportContactData(ContactId contactId) {
        Optional<Contact> contact = findContactById(contactId);
        if (contact.isEmpty()) {
            return Optional.empty();
        }

        List<Conversation> conversations = jdbcClient.sql("SELECT * FROM conversations WHERE contact_id = :contactId")
                .param("contactId", contactId.value())
                .query(PostgresConversationStore::mapConversation)
                .list();

        List<ContactDataExport.ConversationExport> exports = new ArrayList<>();
        for (Conversation conversation : conversations) {
            List<ContactDataExport.StoredMessage> messages = jdbcClient.sql("""
                            SELECT direction, type, content, media_url, created_at
                            FROM messages WHERE conversation_id = :conversationId ORDER BY created_at ASC
                            """)
                    .param("conversationId", conversation.id().value())
                    .query((rs, rowNum) -> new ContactDataExport.StoredMessage(
                            rs.getString("direction"),
                            MessageType.valueOf(rs.getString("type")),
                            rs.getString("content"),
                            rs.getString("media_url"),
                            rs.getTimestamp("created_at").toInstant()))
                    .list();
            exports.add(new ContactDataExport.ConversationExport(conversation.id(), conversation.state(), messages));
        }
        return Optional.of(new ContactDataExport(contact.get(), exports));
    }

    /**
     * Apaga só o contato - conversas, mensagens, handoffs, eventos de
     * outbox, entregas de webhook e tool_calls vinculados saem por
     * cascade (V13__contact_data_cascade_delete.sql), não por uma
     * sequência de DELETEs mantida à mão aqui.
     */
    @Override
    public void deleteContactData(ContactId contactId) {
        jdbcClient.sql("DELETE FROM contacts WHERE id = :id")
                .param("id", contactId.value())
                .update();
    }

    /**
     * media.downloadAuthorization() nunca volta preenchido aqui - so o
     * media_url/media_mime_type sao persistidos (nao ha coluna para o
     * header de autorizacao). Mensagem AUDIO/IMAGE que passa por aqui com
     * uma URL que exigia token (ex.: WhatsApp) nao pode mais ser baixada
     * pelo SpeechToTextPort/VisionPort depois do debounce - o handler do
     * job (feature/pipeline-buffer-scheduler-real) resolve o texto de
     * cada mensagem pendente *antes* de persistir seria mais correto, mas
     * esta' fora do escopo deste metodo; ver Historico do checklist.
     */
    private static InboundMessage mapPendingMessage(ResultSet rs, ConversationId conversationId) throws SQLException {
        String mediaUrl = rs.getString("media_url");
        String mediaMimeType = rs.getString("media_mime_type");
        MediaRef media = mediaUrl == null ? null
                : new MediaRef(URI.create(mediaUrl), null, mediaMimeType, null, null);
        SourceRef source = new SourceRef(rs.getString("source_kind"), rs.getString("channel_account_id"), null);
        ContactRef contact = new ContactRef(
                rs.getString("contact_external_id"), rs.getString("contact_phone"), rs.getString("contact_name"));
        return new InboundMessage(
                rs.getString("external_id"),
                new BotId(rs.getString("bot_id")),
                source,
                contact,
                conversationId.value().toString(),
                MessageType.valueOf(rs.getString("type")),
                rs.getString("content"),
                media,
                rs.getTimestamp("created_at").toInstant(),
                Map.of());
    }

    private static Contact mapContact(ResultSet rs, int rowNum) throws SQLException {
        return new Contact(
                new ContactId(rs.getString("id")),
                rs.getString("external_id"),
                rs.getString("phone"),
                rs.getString("name"),
                rs.getBoolean("opted_out"));
    }

    private static Conversation mapConversation(ResultSet rs, int rowNum) throws SQLException {
        return new Conversation(
                new ConversationId(rs.getObject("id", UUID.class)),
                new BotId(rs.getString("bot_id")),
                new ContactId(rs.getString("contact_id")),
                ConversationState.valueOf(rs.getString("state")),
                rs.getLong("version"),
                rs.getString("summary"),
                rs.getString("assigned_department"));
    }
}
