package io.sector7.bailey.app.observability;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.EventPublisher;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetricsEventPublisherTest {

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationId conversationId = ConversationId.newId();

    private DomainEvent event(String type) {
        return new DomainEvent(UUID.randomUUID(), type, Instant.now(), botId, conversationId, Map.of());
    }

    @Test
    void incrementsOneCounterPerEventTypeAfterDelegatingSuccessfully() {
        AtomicReference<List<DomainEvent>> received = new AtomicReference<>();
        EventPublisher delegate = received::set;
        MetricsEventPublisher metrics = new MetricsEventPublisher(delegate, meterRegistry);

        metrics.publish(List.of(event("reply.generated"), event("handoff.requested")));

        assertThat(received.get()).hasSize(2);
        assertThat(meterRegistry.counter("bailey.events", "type", "reply.generated", "bot_id", "clinica-sorriso").count())
                .isEqualTo(1.0);
        assertThat(meterRegistry.counter("bailey.events", "type", "handoff.requested", "bot_id", "clinica-sorriso").count())
                .isEqualTo(1.0);
    }

    @Test
    void doesNotIncrementWhenTheDelegateThrows() {
        EventPublisher delegate = events -> {
            throw new IllegalStateException("falha ao gravar no outbox");
        };
        MetricsEventPublisher metrics = new MetricsEventPublisher(delegate, meterRegistry);

        assertThatThrownBy(() -> metrics.publish(List.of(event("kb.miss"))))
                .isInstanceOf(IllegalStateException.class);

        assertThat(meterRegistry.counter("bailey.events", "type", "kb.miss", "bot_id", "clinica-sorriso").count())
                .isEqualTo(0.0);
    }
}
