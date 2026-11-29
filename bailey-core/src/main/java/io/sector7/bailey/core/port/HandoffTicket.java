package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record HandoffTicket(String id, BotId botId, ConversationId conversationId, @Nullable String department) {

    public HandoffTicket {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(conversationId, "conversationId");
    }
}
