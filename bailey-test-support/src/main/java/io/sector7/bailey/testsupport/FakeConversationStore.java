package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.OptimisticLockException;
import io.sector7.bailey.core.port.ToolCallRequest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Implementacao em memoria de {@link ConversationStore} para testes do pipeline, sem Postgres. */
public class FakeConversationStore implements ConversationStore {

    private final Map<String, OutboundReply> idempotentReplies = new ConcurrentHashMap<>();
    private final Map<String, Contact> contactsByKey = new ConcurrentHashMap<>();
    private final Map<ContactId, Contact> contactsById = new ConcurrentHashMap<>();
    private final Map<String, ConversationId> conversationIdByContact = new ConcurrentHashMap<>();
    private final Map<ConversationId, Conversation> conversations = new ConcurrentHashMap<>();
    private final Map<ConversationId, List<InboundMessage>> messagesByConversation = new ConcurrentHashMap<>();
    private final Map<ConversationId, SourceRef> sourceRefByConversation = new ConcurrentHashMap<>();
    private final Map<ConversationId, Integer> consumedCountByConversation = new ConcurrentHashMap<>();
    private final Map<ConversationId, HandoffTicket> handoffTicketByConversation = new ConcurrentHashMap<>();
    private final Map<ConversationId, String> pendingCallbackUrlByConversation = new ConcurrentHashMap<>();
    private final Map<ConversationId, ToolCallRequest> pendingToolCallByConversation = new ConcurrentHashMap<>();

    @Override
    public Optional<OutboundReply> findIdempotentReply(BotId botId, SourceRef source, String messageId) {
        return Optional.ofNullable(idempotentReplies.get(idempotencyKey(botId, source, messageId)));
    }

    @Override
    public void recordIdempotentReply(BotId botId, SourceRef source, String messageId, OutboundReply reply) {
        idempotentReplies.put(idempotencyKey(botId, source, messageId), reply);
    }

    @Override
    public Contact findOrCreateContact(BotId botId, ContactRef contactRef) {
        String key = botId.value() + "|" + contactRef.externalId();
        Contact contact = contactsByKey.computeIfAbsent(key, ignored -> new Contact(
                new ContactId(contactRef.externalId()),
                contactRef.externalId(),
                contactRef.phone(),
                contactRef.name(),
                false));
        contactsById.put(contact.id(), contact);
        return contact;
    }

    @Override
    public Optional<Contact> findContactById(ContactId id) {
        return Optional.ofNullable(contactsById.get(id));
    }

    @Override
    public Contact save(Contact contact) {
        contactsById.put(contact.id(), contact);
        contactsByKey.replaceAll((key, value) -> value.id().equals(contact.id()) ? contact : value);
        return contact;
    }

    @Override
    public Conversation findOrCreateConversation(BotId botId, Contact contact, SourceRef source) {
        String key = botId.value() + "|" + contact.id().value();
        ConversationId id = conversationIdByContact.computeIfAbsent(key, ignored -> ConversationId.newId());
        sourceRefByConversation.putIfAbsent(id, source);
        return conversations.computeIfAbsent(id, newId ->
                new Conversation(newId, botId, contact.id(), ConversationState.BOT_ACTIVE, 0L, null, null));
    }

    @Override
    public Optional<Conversation> findConversationById(ConversationId id) {
        return Optional.ofNullable(conversations.get(id));
    }

    @Override
    public Conversation save(Conversation conversation) {
        Conversation current = conversations.get(conversation.id());
        if (current == null || current.version() != conversation.version()) {
            throw new OptimisticLockException("Versao desatualizada para " + conversation.id());
        }
        Conversation updated = new Conversation(
                conversation.id(), conversation.botId(), conversation.contactId(),
                conversation.state(), conversation.version() + 1,
                conversation.summary(), conversation.assignedDepartment());
        conversations.put(updated.id(), updated);
        return updated;
    }

    @Override
    public void appendMessage(ConversationId conversationId, InboundMessage message, String traceId) {
        messagesByConversation.computeIfAbsent(conversationId, ignored -> new ArrayList<>()).add(message);
    }

    @Override
    public int countInboundMessages(ConversationId conversationId) {
        return messagesByConversation.getOrDefault(conversationId, List.of()).size();
    }

    @Override
    public List<InboundMessage> findPendingInboundMessages(ConversationId conversationId) {
        List<InboundMessage> all = messagesByConversation.getOrDefault(conversationId, List.of());
        int consumed = consumedCountByConversation.getOrDefault(conversationId, 0);
        return consumed >= all.size() ? List.of() : List.copyOf(all.subList(consumed, all.size()));
    }

    @Override
    public void markOutboundSent(ConversationId conversationId) {
        consumedCountByConversation.put(
                conversationId, messagesByConversation.getOrDefault(conversationId, List.of()).size());
    }

    @Override
    public Optional<SourceRef> findSourceRef(ConversationId conversationId) {
        return Optional.ofNullable(sourceRefByConversation.get(conversationId));
    }

    @Override
    public void saveHandoffTicket(ConversationId conversationId, HandoffTicket ticket) {
        handoffTicketByConversation.put(conversationId, ticket);
    }

    @Override
    public Optional<HandoffTicket> findHandoffTicket(ConversationId conversationId) {
        return Optional.ofNullable(handoffTicketByConversation.get(conversationId));
    }

    @Override
    public void savePendingCallbackUrl(ConversationId conversationId, String callbackUrl) {
        pendingCallbackUrlByConversation.put(conversationId, callbackUrl);
    }

    @Override
    public Optional<String> takePendingCallbackUrl(ConversationId conversationId) {
        return Optional.ofNullable(pendingCallbackUrlByConversation.remove(conversationId));
    }

    @Override
    public void savePendingToolCall(ConversationId conversationId, ToolCallRequest call) {
        pendingToolCallByConversation.put(conversationId, call);
    }

    @Override
    public Optional<ToolCallRequest> takePendingToolCall(ConversationId conversationId) {
        return Optional.ofNullable(pendingToolCallByConversation.remove(conversationId));
    }

    @Override
    public int purgeMessagesOlderThan(BotId botId, Instant cutoff) {
        int purged = 0;
        for (Conversation conversation : conversations.values()) {
            if (!conversation.botId().equals(botId)) {
                continue;
            }
            List<InboundMessage> messages = messagesByConversation.get(conversation.id());
            if (messages == null) {
                continue;
            }
            int before = messages.size();
            messages.removeIf(message -> message.timestamp().isBefore(cutoff));
            purged += before - messages.size();
        }
        return purged;
    }

    @Override
    public Optional<ContactDataExport> exportContactData(ContactId contactId) {
        Contact contact = contactsById.get(contactId);
        if (contact == null) {
            return Optional.empty();
        }
        List<ContactDataExport.ConversationExport> exports = new ArrayList<>();
        for (Conversation conversation : conversations.values()) {
            if (!conversation.contactId().equals(contactId)) {
                continue;
            }
            List<ContactDataExport.StoredMessage> messages = messagesByConversation
                    .getOrDefault(conversation.id(), List.of()).stream()
                    .map(m -> new ContactDataExport.StoredMessage(
                            "inbound", m.type(), m.text(),
                            m.media() == null || m.media().url() == null ? null : m.media().url().toString(),
                            m.timestamp()))
                    .toList();
            exports.add(new ContactDataExport.ConversationExport(conversation.id(), conversation.state(), messages));
        }
        return Optional.of(new ContactDataExport(contact, exports));
    }

    @Override
    public void deleteContactData(ContactId contactId) {
        List<ConversationId> toRemove = conversations.values().stream()
                .filter(c -> c.contactId().equals(contactId))
                .map(Conversation::id)
                .toList();
        for (ConversationId id : toRemove) {
            conversations.remove(id);
            messagesByConversation.remove(id);
            sourceRefByConversation.remove(id);
            consumedCountByConversation.remove(id);
            handoffTicketByConversation.remove(id);
            pendingCallbackUrlByConversation.remove(id);
            pendingToolCallByConversation.remove(id);
        }
        Contact contact = contactsById.remove(contactId);
        if (contact != null) {
            contactsByKey.values().removeIf(c -> c.id().equals(contactId));
        }
    }

    /** Ajuda os testes a inspecionar o que foi persistido; nao faz parte do contrato de ConversationStore. */
    public List<InboundMessage> messagesOf(ConversationId conversationId) {
        return List.copyOf(messagesByConversation.getOrDefault(conversationId, List.of()));
    }

    private static String idempotencyKey(BotId botId, SourceRef source, String messageId) {
        return botId.value() + "|" + source.kind() + "|" + messageId;
    }
}
