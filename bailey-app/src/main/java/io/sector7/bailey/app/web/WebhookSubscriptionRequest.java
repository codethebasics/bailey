package io.sector7.bailey.app.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** JSON em snake_case (AGENTS.md convencoes); url/secret sao uma palavra, so event_types precisa de @JsonProperty. */
public record WebhookSubscriptionRequest(
        @NotBlank String url,
        @NotBlank String secret,
        @JsonProperty("event_types") @NotEmpty List<String> eventTypes
) {
}
