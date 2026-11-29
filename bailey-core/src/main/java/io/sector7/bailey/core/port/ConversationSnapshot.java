package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;

import java.util.List;
import java.util.Objects;

public record ConversationSnapshot(
        ConversationId id,
        BotId botId,
        ContactRef contact,
        List<String> recentMessages
) {

    public ConversationSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(contact, "contact");
        recentMessages = List.copyOf(recentMessages);
    }
}
