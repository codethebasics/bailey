package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.DomainEvent;

import java.util.List;

public interface EventPublisher {

    /** Grava no outbox na mesma transacao da operacao que originou os eventos. */
    void publish(List<DomainEvent> events);
}
