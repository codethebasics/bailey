package io.sector7.bailey.app.config;

import io.sector7.bailey.adapters.alert.telegram.TelegramAlertPort;
import io.sector7.bailey.core.port.AlertPort;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Seleciona o AlertPort real da instância (ARCHITECTURE.md seção 17, M5).
 * Telegram é o único canal hoje (TelegramAlertPort) - sem bot-
 * token/chat-id configurados (AGENTS.md regra 11: sem default de
 * proposito), o bean fica {@code null} e os dois gatilhos concretos
 * (WebhookDeliveryJob DLQ, FallbackLlmPort esgotado) simplesmente não
 * notificam nada externo, mesmo padrão de outros beans opcionais deste
 * projeto (ex. {@code CallbackNotifier}).
 */
@Configuration
public class AlertConfiguration {

    @Bean
    public @Nullable AlertPort alertPort(RestClient restClient,
            @Value("${bailey.alert.telegram.bot-token:}") String botToken,
            @Value("${bailey.alert.telegram.chat-id:}") String chatId,
            @Value("${bailey.alert.telegram.base-url:https://api.telegram.org}") String baseUrl) {
        if (botToken == null || botToken.isBlank() || chatId == null || chatId.isBlank()) {
            return null;
        }
        return new TelegramAlertPort(restClient, baseUrl, botToken, chatId);
    }
}
