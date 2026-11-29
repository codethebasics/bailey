package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;

import java.util.Objects;

public record ToolContext(BotId botId, ConversationId conversationId) {

    public ToolContext {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(conversationId, "conversationId");
    }
}
