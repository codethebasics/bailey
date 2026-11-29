package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.DomainEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FakeEventPublisherTest {

    @Test
    void publishAccumulatesEventsAcrossCalls() {
        FakeEventPublisher publisher = new FakeEventPublisher();
        DomainEvent first = new DomainEvent(UUID.randomUUID(), "message.received", Instant.now(),
                new BotId("clinica-sorriso"), ConversationId.newId(), Map.of());
        DomainEvent second = new DomainEvent(UUID.randomUUID(), "kb.miss", Instant.now(),
                new BotId("clinica-sorriso"), ConversationId.newId(), Map.of());

        publisher.publish(List.of(first));
        publisher.publish(List.of(second));

        assertThat(publisher.publishedEvents()).containsExactly(first, second);
    }
}
