package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.port.AlertPort;

import java.util.ArrayList;
import java.util.List;

/** AlertPort em memoria: acumula tudo que foi alertado para asserts de teste. */
public class FakeAlertPort implements AlertPort {

    public record Alert(String subject, String message) {
    }

    private final List<Alert> alerts = new ArrayList<>();

    @Override
    public void alert(String subject, String message) {
        alerts.add(new Alert(subject, message));
    }

    public List<Alert> alerts() {
        return List.copyOf(alerts);
    }
}
