package io.sector7.bailey.app.config;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Credenciais do WhatsApp Cloud API (ARCHITECTURE.md secao 7, M2), lidas
 * de application.yml/env (AGENTS.md regra 11 - nunca hardcoded).
 * {@code enabled} e false por padrao de proposito: sem conta WhatsApp
 * configurada, a aplicacao ainda sobe normalmente (so o canal nao existe -
 * ver WhatsAppCloudChannelConfiguration) em vez de falhar o startup, mesmo
 * padrao que ANTHROPIC_API_KEY/OPENAI_API_KEY ja seguem no docker-compose.
 */
@ConfigurationProperties(prefix = "bailey.channels.whatsapp-cloud")
public record WhatsAppCloudProperties(
        boolean enabled,
        @Nullable String accessToken,
        @Nullable String phoneNumberId,
        @Nullable String appSecret,
        @Nullable String verifyToken,
        @Nullable String apiVersion,
        @Nullable String graphBaseUrl
) {

    public WhatsAppCloudProperties {
        apiVersion = apiVersion == null || apiVersion.isBlank() ? "v21.0" : apiVersion;
        // default real (produção); testes de ponta a ponta apontam para o WireMock -
        // ver WhatsAppCloudChannelAdapter, que já suportava isso desde feature/adapter-channel-whatsappcloud.
        graphBaseUrl = graphBaseUrl == null || graphBaseUrl.isBlank() ? "https://graph.facebook.com" : graphBaseUrl;
    }
}
