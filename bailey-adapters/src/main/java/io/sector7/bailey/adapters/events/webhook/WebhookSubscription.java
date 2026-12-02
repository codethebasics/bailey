package io.sector7.bailey.adapters.events.webhook;

import io.sector7.bailey.core.domain.BotId;

import java.util.List;
import java.util.Objects;

public record WebhookSubscription(String id, BotId botId, String url, List<String> eventTypes) {

    public WebhookSubscription {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(url, "url");
        eventTypes = List.copyOf(eventTypes);
    }
}
