package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/**
 * lastInboundMessageAt: quando a ultima mensagem do contato chegou, se
 * conhecido. Nem todo canal usa isso, mas quem usa (ex.: WhatsApp Cloud
 * API, janela de 24h) precisa dessa informacao para decidir entre
 * mensagem livre e template aprovado - ver ChannelPort#send.
 */
public record SendContext(BotId botId, ConversationId conversationId, @Nullable Instant lastInboundMessageAt) {

    public SendContext {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(conversationId, "conversationId");
    }
}
