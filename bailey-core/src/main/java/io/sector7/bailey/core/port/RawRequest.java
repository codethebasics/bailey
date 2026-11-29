package io.sector7.bailey.core.port;

import java.util.Map;
import java.util.Objects;

public record RawRequest(Map<String, String> headers, byte[] body) {

    public RawRequest {
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");
        headers = Map.copyOf(headers);
    }
}
