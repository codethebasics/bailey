package io.sector7.bailey.app.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Objects;

/**
 * Garante que a tabela {@code bots} tenha uma linha para o bot desta
 * instância. {@code bots} nunca é lida pela aplicação (só âncora de
 * integridade referencial para {@code conversations}/{@code outbox_events}/
 * etc.) - sem essa linha, a primeira mensagem de uma instância nova
 * falha com violação de FK antes de qualquer conversa existir, achado
 * ao rodar o smoke test de {@code docs/PROVISIONING_RUNBOOK.md}.
 *
 * <p>Diferente de {@link io.sector7.bailey.app.security.ApiKeyBootstrap}:
 * roda sempre, sem flag de opt-in - não cria segredo nenhum, só
 * espelha a configuração que já existe em {@link BotProperties}. Não
 * sobrescreve uma linha já existente (nenhum código lê {@code bots.name},
 * mas não há motivo para pisar num valor que já esteja lá).
 */
public final class BotBootstrap implements ApplicationRunner {

    private final JdbcClient jdbcClient;
    private final BotProperties botProperties;

    public BotBootstrap(JdbcClient jdbcClient, BotProperties botProperties) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.botProperties = Objects.requireNonNull(botProperties, "botProperties");
    }

    @Override
    public void run(ApplicationArguments args) {
        jdbcClient.sql("""
                        INSERT INTO bots (id, name) VALUES (:id, :id)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", botProperties.id())
                .update();
    }
}
