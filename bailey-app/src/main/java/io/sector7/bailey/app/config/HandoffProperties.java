package io.sector7.bailey.app.config;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Seleciona o HandoffPort real da instancia (M3). {@code adapter} default
 * "logging" (so loga, nenhuma entrega real) para o app continuar subindo
 * sem credenciais configuradas - mesmo padrao de default seguro do
 * WhatsAppCloudProperties.
 */
@ConfigurationProperties(prefix = "bailey.handoff")
public record HandoffProperties(String adapter, @Nullable Webhook webhook) {

    public HandoffProperties {
        adapter = adapter == null || adapter.isBlank() ? "logging" : adapter;
    }

    public record Webhook(@Nullable String url, @Nullable String secret) {
    }
}
