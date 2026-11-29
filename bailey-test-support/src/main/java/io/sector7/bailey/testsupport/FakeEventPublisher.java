package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.EventPublisher;

import java.util.ArrayList;
import java.util.List;

/** EventPublisher em memoria: acumula tudo que foi publicado para asserts de teste. */
public class FakeEventPublisher implements EventPublisher {

    private final List<DomainEvent> published = new ArrayList<>();

    @Override
    public void publish(List<DomainEvent> events) {
        published.addAll(events);
    }

    public List<DomainEvent> publishedEvents() {
        return List.copyOf(published);
    }
}
