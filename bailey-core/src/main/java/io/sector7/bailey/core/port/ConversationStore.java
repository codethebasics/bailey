package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.SourceRef;

import java.util.Optional;

/**
 * Persistencia de contatos, conversas, mensagens, estado e idempotencia
 * (ARCHITECTURE.md secao 7 e 15).
 */
public interface ConversationStore {

    /** Resultado armazenado para {@code botId + source.kind + messageId}, se a mensagem ja foi processada. */
    Optional<OutboundReply> findIdempotentReply(BotId botId, SourceRef source, String messageId);

    void recordIdempotentReply(BotId botId, SourceRef source, String messageId, OutboundReply reply);

    Contact findOrCreateContact(BotId botId, ContactRef contactRef);

    Optional<Contact> findContactById(ContactId id);

    /** Upsert simples; Contact nao tem versionamento otimista (ao contrario de Conversation). */
    Contact save(Contact contact);

    Conversation findOrCreateConversation(BotId botId, Contact contact, SourceRef source);

    Optional<Conversation> findConversationById(ConversationId id);

    /** Atualiza estado/versao; lanca {@link OptimisticLockException} se {@code conversation.version()} estiver desatualizada. */
    Conversation save(Conversation conversation);

    void appendMessage(ConversationId conversationId, InboundMessage message, String traceId);
}
