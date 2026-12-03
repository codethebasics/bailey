package io.sector7.bailey.app.security;

import io.sector7.bailey.app.config.BotProperties;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Objects;
import java.util.UUID;

/**
 * Bootstrap de API key (M6, `IMPLEMENTATION_CHECKLIST.md` seção
 * "Provisionamento automatizado"): sem isso, a primeira chave de uma
 * instância nova só existia via INSERT manual na tabela `api_keys` -
 * inviável pra um painel/orquestrador que provisiona instâncias por
 * automação, sem acesso direto ao banco.
 *
 * <p>{@code bailey.security.bootstrap-api-key} vazio (padrão) é um
 * no-op completo - nenhuma instância que não configurar isso
 * explicitamente tem seu comportamento alterado. Idempotente: só
 * insere se a tabela estiver vazia, pra não recriar/duplicar a chave
 * em todo restart, e pra não sobrescrever chaves já criadas por outro
 * meio (ex. SQL manual, como antes desta classe existir).
 */
public final class ApiKeyBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyBootstrap.class);

    /** Todos os escopos existentes hoje (SecurityConfiguration) - a chave de bootstrap não é "menos privilegiada", é a primeira e única até o operador criar outras. */
    private static final String ALL_SCOPES_ARRAY_LITERAL =
            "ARRAY['messages:write','events:manage','handoff:write','kb:write','lgpd:write']";

    private final JdbcClient jdbcClient;
    private final BotProperties botProperties;
    private final @Nullable String rawApiKey;

    public ApiKeyBootstrap(JdbcClient jdbcClient, BotProperties botProperties, @Nullable String rawApiKey) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.botProperties = Objects.requireNonNull(botProperties, "botProperties");
        this.rawApiKey = rawApiKey;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (rawApiKey == null || rawApiKey.isBlank()) {
            return;
        }

        long existing = jdbcClient.sql("SELECT count(*) FROM api_keys").query(Long.class).single();
        if (existing > 0) {
            log.info("Bootstrap de API key ignorado: a tabela api_keys já tem {} chave(s).", existing);
            return;
        }

        jdbcClient.sql("""
                        INSERT INTO api_keys (id, name, key_hash, scopes, bot_ids)
                        VALUES (:id, 'bootstrap', :hash, %s, ARRAY[:botId])
                        """.formatted(ALL_SCOPES_ARRAY_LITERAL))
                .param("id", UUID.randomUUID())
                .param("hash", ApiKeyHasher.hash(rawApiKey))
                .param("botId", botProperties.id())
                .update();
        log.info("API key de bootstrap criada para o bot '{}'.", botProperties.id());
    }
}
