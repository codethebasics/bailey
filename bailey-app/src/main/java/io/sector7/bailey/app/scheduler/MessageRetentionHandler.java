package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.app.config.BotProperties;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.pipeline.PurgeExpiredMessages;

import java.time.Duration;
import java.util.Objects;

/**
 * Executa o job {@code message_retention} (SchedulerConfiguration,
 * feature/app-business-metrics, ARCHITECTURE.md seção 16): apaga
 * mensagens mais antigas que {@code bailey.bot.retention-days}, com
 * fallback de 180 dias (mesmo default do exemplo de bot-YAML em
 * ARCHITECTURE.md) quando não configurado. Extraído da RecurringTask
 * para ficar testável sem precisar esperar o FixedDelay de 24h de verdade
 * (diferente de webhook_delivery/release_handoff_timeout, cujo intervalo
 * curto permite um teste e2e com o Scheduler real).
 */
public final class MessageRetentionHandler {

    private static final int DEFAULT_RETENTION_DAYS = 180;

    private final PurgeExpiredMessages purgeExpiredMessages;
    private final BotProperties botProperties;

    public MessageRetentionHandler(PurgeExpiredMessages purgeExpiredMessages, BotProperties botProperties) {
        this.purgeExpiredMessages = Objects.requireNonNull(purgeExpiredMessages, "purgeExpiredMessages");
        this.botProperties = Objects.requireNonNull(botProperties, "botProperties");
    }

    public void run() {
        Integer retentionDays = botProperties.retentionDays();
        Duration retention = Duration.ofDays(retentionDays == null ? DEFAULT_RETENTION_DAYS : retentionDays);
        purgeExpiredMessages.purge(new BotId(botProperties.id()), retention);
    }
}
