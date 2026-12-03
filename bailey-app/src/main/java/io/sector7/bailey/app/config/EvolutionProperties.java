package io.sector7.bailey.app.config;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Credenciais do canal Evolution API (ARCHITECTURE.md seção 7, M2;
 * composição real pós-tag m2-whatsapp), lidas de application.yml/env
 * (AGENTS.md regra 11 - nunca hardcoded). {@code enabled} é false por
 * padrão de propósito, mesmo motivo do WhatsAppCloudProperties: sem
 * instância Evolution configurada, a aplicação ainda sobe normalmente
 * (só o canal não existe - ver EvolutionChannelConfiguration).
 *
 * <p>Sem default para {@code base-url}: diferente do WhatsApp Cloud
 * API (um único endpoint oficial, {@code graph.facebook.com}), a
 * Evolution API é self-hosted - não há um valor universal razoável.
 */
@ConfigurationProperties(prefix = "bailey.channels.evolution")
public record EvolutionProperties(
        boolean enabled,
        @Nullable String instanceName,
        @Nullable String apiKey,
        @Nullable String baseUrl
) {
}
