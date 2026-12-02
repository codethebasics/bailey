package io.sector7.bailey.app.web;

import io.sector7.bailey.adapters.events.webhook.WebhookSubscription;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.app.config.BotProperties;
import io.sector7.bailey.core.domain.BotId;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * POST /v1/webhooks/subscriptions (ARCHITECTURE.md secao 9, escopo
 * events:manage - SecurityConfiguration). Assina eventos de dominio
 * (DomainEvent, outbox) por tipo; a entrega de verdade (HMAC,
 * retentativas) e feature/adapter-webhook-delivery, item separado.
 */
@RestController
@RequestMapping("/v1/webhooks/subscriptions")
public class WebhookSubscriptionsController {

    private final WebhookSubscriptionRepository repository;
    private final BotProperties botProperties;

    public WebhookSubscriptionsController(WebhookSubscriptionRepository repository, BotProperties botProperties) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.botProperties = Objects.requireNonNull(botProperties, "botProperties");
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody WebhookSubscriptionRequest request) {
        WebhookSubscription subscription = repository.create(
                new BotId(botProperties.id()), request.url(), request.secret(), request.eventTypes());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", subscription.id());
        body.put("url", subscription.url());
        body.put("event_types", subscription.eventTypes());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }
}
