package io.sector7.bailey.app.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.EventPublisher;

import java.util.List;
import java.util.Objects;

/**
 * Decora {@link EventPublisher} com métricas de negócio via Micrometer
 * (ARCHITECTURE.md seção 17, M5: "mensagens por período, taxa de
 * resolução, taxa de transbordo, kb.miss..."). Todos esses sinais já
 * passam por aqui como {@link DomainEvent} - {@code reply.generated} a
 * cada turno despachado, {@code handoff.requested} a cada transbordo,
 * {@code kb.miss} a cada resposta sem evidência - um contador por tipo
 * cobre a maior parte das métricas pedidas sem precisar instrumentar
 * nada dentro do core (que não pode depender de Micrometer, AGENTS.md
 * regra 1) nem decorar {@code Agent}/{@code HandleInboundMessage}
 * (classes concretas, não interfaces - sem ponto de substituição como
 * {@code EventPublisher}/{@code ToolPort}/{@code LlmPort} têm).
 *
 * <p>Fica em {@code bailey-app}, não em {@code bailey-adapters}: evita
 * uma dependência nova de Micrometer nesse módulo (AGENTS.md regra 15) -
 * {@code bailey-app} já tem Micrometer de verdade via
 * {@code spring-boot-starter-actuator}.
 *
 * <p>Incrementa só depois que {@link #publish} de verdade terminar sem
 * lançar - conta o que foi persistido, não o que foi tentado (se a
 * escrita falhar, a transação do {@code Dispatcher} é desfeita e o
 * evento não aconteceu de verdade).
 */
public final class MetricsEventPublisher implements EventPublisher {

    private final EventPublisher delegate;
    private final MeterRegistry meterRegistry;

    public MetricsEventPublisher(EventPublisher delegate, MeterRegistry meterRegistry) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
    }

    @Override
    public void publish(List<DomainEvent> events) {
        delegate.publish(events);
        for (DomainEvent event : events) {
            meterRegistry.counter("bailey.events", "type", event.type(), "bot_id", event.botId().value()).increment();
        }
    }
}
