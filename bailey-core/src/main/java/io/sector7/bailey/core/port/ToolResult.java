package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.DomainEvent;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * @param events eventos de dominio que esta execucao especifica deve gerar
 *               (ex.: {@code lead.qualified} para {@code collect_lead}) -
 *               vazio na maioria das ferramentas (ex.: http-tool generica).
 *               Nao e o ToolPort que publica - ele so reporta; quem
 *               efetivamente grava no outbox e o Dispatcher, na mesma
 *               transacao do resto do turno (ARCHITECTURE.md secao 6.7),
 *               depois de {@link Agent}/{@code HandleInboundMessage}
 *               acumularem estes eventos ao longo do turno.
 */
public record ToolResult(boolean success, String outputJson, @Nullable String error, List<DomainEvent> events) {

    public ToolResult {
        events = List.copyOf(events);
    }

    public ToolResult(boolean success, String outputJson, @Nullable String error) {
        this(success, outputJson, error, List.of());
    }
}
