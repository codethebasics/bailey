package io.sector7.bailey.app.security;

import java.util.List;
import java.util.Objects;

public record ApiKeyRecord(String id, String name, List<String> scopes, List<String> botIds) {

    public ApiKeyRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        scopes = List.copyOf(scopes);
        botIds = List.copyOf(botIds);
    }
}
