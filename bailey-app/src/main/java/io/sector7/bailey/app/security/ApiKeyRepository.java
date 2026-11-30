package io.sector7.bailey.app.security;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Le api_keys (V4__api_keys_schema.sql) para o ApiKeyAuthenticationFilter. */
public final class ApiKeyRepository {

    private final JdbcClient jdbcClient;

    public ApiKeyRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
    }

    public Optional<ApiKeyRecord> findActiveByHash(String keyHash) {
        return jdbcClient.sql("""
                        SELECT id, name, scopes, bot_ids FROM api_keys
                        WHERE key_hash = :keyHash AND revoked_at IS NULL
                        """)
                .param("keyHash", keyHash)
                .query(ApiKeyRepository::mapRow)
                .optional();
    }

    private static ApiKeyRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ApiKeyRecord(
                rs.getObject("id", java.util.UUID.class).toString(),
                rs.getString("name"),
                toList(rs.getArray("scopes")),
                toList(rs.getArray("bot_ids")));
    }

    private static List<String> toList(Array sqlArray) throws SQLException {
        return List.of((String[]) sqlArray.getArray());
    }
}
