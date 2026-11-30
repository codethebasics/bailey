package io.sector7.bailey.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Um bucket (token bucket classico, capacity/refillPeriod) por chave de
 * API autenticada - ver RateLimitFilter. M1 roda uma unica instancia, por
 * isso o bucket e local (em memoria), nao compartilhado via Redis.
 */
@ConfigurationProperties(prefix = "bailey.rate-limit")
public record RateLimitProperties(int capacity, Duration refillPeriod) {
}
