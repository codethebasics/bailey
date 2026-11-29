package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.OutboundReply;

public sealed interface IngestResult {

    record Accepted(Conversation conversation, Contact contact) implements IngestResult {}

    /** Mensagem repetida (mesma botId + source.kind + messageId): descartada, devolve a resposta anterior. */
    record Duplicate(OutboundReply previousReply) implements IngestResult {}
}
