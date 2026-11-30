package io.sector7.bailey.app.db;

import io.sector7.bailey.adapters.tx.SpringTransactionRunner;
import io.sector7.bailey.core.port.TransactionRunner;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova que SpringTransactionRunner e atomico de verdade contra um Postgres
 * real (Testcontainers): se work() lanca, o que foi escrito dentro e
 * desfeito; se work() termina normal, fica commitado.
 */
@Testcontainers
class SpringTransactionRunnerTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private TransactionRunner runner;
    private JdbcClient jdbcClient;

    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        DataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbcClient = JdbcClient.create(dataSource);
        runner = new SpringTransactionRunner(new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    @Test
    void returnsTheWorkResultWhenItCompletesNormally() {
        String result = runner.inTransaction(() -> "ok");

        assertThat(result).isEqualTo("ok");
    }

    @Test
    void commitsWritesMadeInsideWork() {
        runner.inTransaction(() -> {
            jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('bot-commit', 'Bot Commit')").update();
            return null;
        });

        Long count = (Long) jdbcClient.sql("SELECT count(*) FROM bots WHERE id = 'bot-commit'").query().singleValue();
        assertThat(count).isEqualTo(1L);
    }

    @Test
    void rollsBackWritesMadeInsideWorkWhenItThrows() {
        assertThatThrownBy(() -> runner.inTransaction(() -> {
            jdbcClient.sql("INSERT INTO bots (id, name) VALUES ('bot-rollback', 'Bot Rollback')").update();
            throw new IllegalStateException("falha de proposito");
        })).isInstanceOf(IllegalStateException.class).hasMessage("falha de proposito");

        Long count = (Long) jdbcClient.sql("SELECT count(*) FROM bots WHERE id = 'bot-rollback'").query().singleValue();
        assertThat(count).isEqualTo(0L);
    }
}
