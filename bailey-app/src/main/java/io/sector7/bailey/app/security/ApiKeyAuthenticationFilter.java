package io.sector7.bailey.app.security;

import io.sector7.bailey.app.config.BotProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

/**
 * Le "Authorization: Bearer <chave>", acha a api_key pelo hash e,
 * se ela permitir o bot desta instancia (M1 e single-tenant - ver
 * feature/bot-config-m1), autentica a requisicao com os escopos da chave
 * como authorities. Chave ausente, desconhecida, revogada ou que nao
 * permite este bot simplesmente segue sem autenticar - quem decide o que
 * fazer com isso e o SecurityConfiguration (401 x 403).
 */
public final class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final ApiKeyRepository apiKeyRepository;
    private final String allowedBotId;

    public ApiKeyAuthenticationFilter(ApiKeyRepository apiKeyRepository, BotProperties botProperties) {
        this.apiKeyRepository = Objects.requireNonNull(apiKeyRepository, "apiKeyRepository");
        this.allowedBotId = Objects.requireNonNull(botProperties, "botProperties").id();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String rawKey = header.substring(BEARER_PREFIX.length());
            apiKeyRepository.findActiveByHash(ApiKeyHasher.hash(rawKey))
                    .filter(key -> key.botIds().contains(allowedBotId))
                    .ifPresent(this::authenticate);
        }
        chain.doFilter(request, response);
    }

    private void authenticate(ApiKeyRecord key) {
        var authorities = key.scopes().stream().map(SimpleGrantedAuthority::new).toList();
        var authentication = new UsernamePasswordAuthenticationToken(key.name(), null, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
