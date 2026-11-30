package io.sector7.bailey.app.observability;

import io.sector7.bailey.app.config.BotProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/**
 * Preenche o MDC (traceId, botId) no inicio de toda requisicao, para
 * correlacionar os logs estruturados (logback-spring.xml) de ponta a
 * ponta - inclusive os emitidos pelos filtros de seguranca, que rodam
 * depois deste na cadeia (ObservabilityConfiguration registra este
 * filtro com a maior precedencia). conversationId e preenchido mais
 * adiante, quando a conversa e resolvida (PostgresConversationStore),
 * porque so ali ele e conhecido.
 */
public final class ObservabilityFilter extends OncePerRequestFilter {

    public static final String TRACE_ID_ATTRIBUTE = "bailey.traceId";

    private final String botId;

    public ObservabilityFilter(BotProperties botProperties) {
        this.botId = Objects.requireNonNull(botProperties, "botProperties").id();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString();
        request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
        MDC.put("traceId", traceId);
        MDC.put("botId", botId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }
}
