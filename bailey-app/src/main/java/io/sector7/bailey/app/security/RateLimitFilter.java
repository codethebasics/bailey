package io.sector7.bailey.app.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import io.sector7.bailey.app.config.RateLimitProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Um bucket por chave de API ja autenticada (ApiKeyAuthenticationFilter
 * roda antes deste filtro e preenche o SecurityContext). Requisicoes sem
 * autenticacao nao sao limitadas aqui - elas ja vao ser rejeitadas (401)
 * na etapa de autorizacao, mais adiante na cadeia.
 */
public final class RateLimitFilter extends OncePerRequestFilter {

    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final RateLimitProperties properties;

    public RateLimitFilter(RateLimitProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (isAuthenticatedApiKey(authentication)) {
            Bucket bucket = buckets.computeIfAbsent(authentication.getName(), key -> newBucket());
            if (!bucket.tryConsume(1)) {
                // jakarta.servlet.http.HttpServletResponse nao tem uma constante para 429.
                response.setStatus(429);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean isAuthenticatedApiKey(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private Bucket newBucket() {
        Bandwidth limit = Bandwidth.classic(properties.capacity(), Refill.greedy(properties.capacity(), properties.refillPeriod()));
        return Bucket.builder().addLimit(limit).build();
    }
}
