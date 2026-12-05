package io.sector7.bailey.app.config;

import io.sector7.bailey.app.security.ApiKeyAuthenticationFilter;
import io.sector7.bailey.app.security.ApiKeyBootstrap;
import io.sector7.bailey.app.security.ApiKeyRepository;
import io.sector7.bailey.app.security.RateLimitFilter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Autenticacao via API key (ARCHITECTURE.md secao 9): sem sessao, sem
 * login form/basic - so o ApiKeyAuthenticationFilter decide quem esta
 * autenticado. messages:write e exigido para POST /v1/messages,
 * events:manage para POST/DELETE /v1/webhooks/subscriptions, handoff:write para
 * POST /v1/conversations/{id}/handoff/release e /close, kb:write para
 * POST/DELETE /v1/kb/documents (administracao da KB, M5), lgpd:write
 * para GET /v1/contacts/{externalId}/export e DELETE /v1/contacts/{externalId}
 * (M5) - os demais escopos (conversations:read) entram junto dos
 * endpoints que ainda nao existem.
 */
@Configuration
public class SecurityConfiguration {

    @Bean
    public ApiKeyRepository apiKeyRepository(JdbcClient jdbcClient) {
        return new ApiKeyRepository(jdbcClient);
    }

    /**
     * M6 ("Provisionamento automatizado"): sem {@code bailey.security.bootstrap-api-key}
     * configurado (padrão), não faz nada - nenhuma instância existente
     * muda de comportamento. Pensado pra um painel/orquestrador
     * provisionar uma instância nova e já saber qual chave usar, sem
     * precisar de acesso direto ao banco.
     */
    @Bean
    public ApiKeyBootstrap apiKeyBootstrap(JdbcClient jdbcClient, BotProperties botProperties,
            @Value("${bailey.security.bootstrap-api-key:}") String bootstrapApiKey) {
        return new ApiKeyBootstrap(jdbcClient, botProperties, bootstrapApiKey);
    }

    @Bean
    public ApiKeyAuthenticationFilter apiKeyAuthenticationFilter(ApiKeyRepository apiKeyRepository, BotProperties botProperties) {
        return new ApiKeyAuthenticationFilter(apiKeyRepository, botProperties);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ApiKeyAuthenticationFilter apiKeyAuthenticationFilter,
            RateLimitFilter rateLimitFilter) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // sondas de orquestrador (Docker, Kubernetes) batem aqui sem credencial;
                        // so health/info sao expostos (management.endpoints.web.exposure.include).
                        .requestMatchers("/actuator/**").permitAll()
                        // forward interno do ErrorPageFilter para qualquer exceção não mapeada por
                        // ApiExceptionHandler. Sem isso, essa segunda passada pela cadeia (stateless,
                        // sem contexto pra reaproveitar) cai anônima e todo erro real (500, 404 de
                        // framework etc.) vira um 401 generico, mascarando a causa de verdade.
                        .requestMatchers("/error").permitAll()
                        // webhook de canal (WhatsApp etc.) e autenticado pela assinatura do
                        // provedor (ChannelPort#verifyWebhook) ou pelo hub.verify_token do
                        // handshake GET (WhatsAppCloudWebhookVerificationController), nao por
                        // API key - ver ChannelWebhookController.
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/channels/**").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/channels/**").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/v1/messages").hasAuthority("messages:write")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/v1/webhooks/subscriptions").hasAuthority("events:manage")
                        .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/v1/webhooks/subscriptions/*").hasAuthority("events:manage")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/v1/conversations/*/handoff/release").hasAuthority("handoff:write")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/v1/conversations/*/close").hasAuthority("handoff:write")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/v1/kb/documents").hasAuthority("kb:write")
                        .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/v1/kb/documents/*").hasAuthority("kb:write")
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/v1/contacts/*/export").hasAuthority("lgpd:write")
                        .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/v1/contacts/*").hasAuthority("lgpd:write")
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, ex) -> response.sendError(HttpServletResponse.SC_UNAUTHORIZED))
                        .accessDeniedHandler((request, response, ex) -> response.sendError(HttpServletResponse.SC_FORBIDDEN)))
                .addFilterBefore(apiKeyAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                // roda depois do ApiKeyAuthenticationFilter: so limita quem ja foi autenticado por chave.
                .addFilterAfter(rateLimitFilter, ApiKeyAuthenticationFilter.class);
        return http.build();
    }
}
