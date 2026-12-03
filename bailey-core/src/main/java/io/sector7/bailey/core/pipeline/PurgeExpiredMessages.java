package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.ConversationStore;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * Job de retenção (ARCHITECTURE.md seção 16, M5): apaga mensagens mais
 * antigas que o período configurado para o bot. Só mensagens - a
 * conversa e o contato continuam existindo, só sem o histórico vencido.
 */
public final class PurgeExpiredMessages {

    private final ConversationStore store;
    private final Clock clock;

    public PurgeExpiredMessages(ConversationStore store, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public int purge(BotId botId, Duration retention) {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(retention, "retention");
        return store.purgeMessagesOlderThan(botId, clock.instant().minus(retention));
    }
}
