package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.EventPublisher;

import java.util.ArrayList;
import java.util.List;

final class InMemoryEventPublisher implements EventPublisher {

    private final List<DomainEvent> published = new ArrayList<>();

    @Override
    public void publish(List<DomainEvent> events) {
        published.addAll(events);
    }

    List<DomainEvent> publishedEvents() {
        return List.copyOf(published);
    }
}
