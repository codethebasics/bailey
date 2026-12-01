package io.sector7.bailey.app.db;

import com.github.kagkarlsson.scheduler.SchedulerClient;
import io.sector7.bailey.adapters.scheduler.dbscheduler.DbSchedulerJobScheduler;
import io.sector7.bailey.core.port.JobScheduler;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova DbSchedulerJobScheduler contra um Postgres real (Testcontainers),
 * migrado pela V5__scheduled_tasks_schema.sql (DDL oficial do db-scheduler
 * - nao reinventada aqui, so copiada do projeto upstream).
 */
@Testcontainers
class DbSchedulerJobSchedulerTest {

    @Container
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private JdbcClient jdbcClient;
    private JobScheduler scheduler;

    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbcClient = JdbcClient.create(dataSource);
        SchedulerClient client = SchedulerClient.Builder.create(dataSource).build();
        scheduler = new DbSchedulerJobScheduler(client);
    }

    @Test
    void scheduleOrRescheduleInsertsANewRowOnFirstCall() {
        Instant runAt = Instant.parse("2026-11-30T12:00:06Z");

        scheduler.scheduleOrReschedule("buffer:conv-1", "process_buffered_turn", runAt,
                Map.of("conversationId", "conv-1", "botId", "exemplo"));

        Map<String, Object> row = jdbcClient.sql(
                        "SELECT task_name, task_instance, execution_time FROM scheduled_tasks WHERE task_instance = :id")
                .param("id", "buffer:conv-1")
                .query()
                .singleRow();
        assertThat(row.get("task_name")).isEqualTo("process_buffered_turn");
        assertThat(((java.sql.Timestamp) row.get("execution_time")).toInstant()).isEqualTo(runAt);
    }

    @Test
    void scheduleOrRescheduleUpdatesTheExistingRowInsteadOfInsertingASecondOne() {
        Instant first = Instant.parse("2026-11-30T12:00:06Z");
        Instant second = first.plusSeconds(4);

        scheduler.scheduleOrReschedule("buffer:conv-1", "process_buffered_turn", first, Map.of("count", "1"));
        scheduler.scheduleOrReschedule("buffer:conv-1", "process_buffered_turn", second, Map.of("count", "2"));

        Long rowCount = (Long) jdbcClient.sql("SELECT count(*) FROM scheduled_tasks WHERE task_instance = :id")
                .param("id", "buffer:conv-1")
                .query()
                .singleValue();
        assertThat(rowCount).isEqualTo(1L);

        Map<String, Object> row = jdbcClient.sql(
                        "SELECT execution_time FROM scheduled_tasks WHERE task_instance = :id")
                .param("id", "buffer:conv-1")
                .query()
                .singleRow();
        assertThat(((java.sql.Timestamp) row.get("execution_time")).toInstant()).isEqualTo(second);
    }

    @Test
    void differentJobIdsProduceIndependentRows() {
        Instant runAt = Instant.parse("2026-11-30T12:00:06Z");

        scheduler.scheduleOrReschedule("buffer:conv-1", "process_buffered_turn", runAt, Map.of());
        scheduler.scheduleOrReschedule("buffer:conv-2", "process_buffered_turn", runAt, Map.of());

        Long rowCount = (Long) jdbcClient.sql("SELECT count(*) FROM scheduled_tasks").query().singleValue();
        assertThat(rowCount).isEqualTo(2L);
    }

    @Test
    void scheduleInsertsAOneOffJobWithAGeneratedId() {
        Instant runAt = Instant.parse("2026-11-30T12:00:06Z");

        scheduler.schedule("retention_cleanup", runAt, Map.of());

        Map<String, Object> row = jdbcClient.sql(
                        "SELECT task_name FROM scheduled_tasks WHERE task_name = 'retention_cleanup'")
                .query()
                .singleRow();
        assertThat(row.get("task_name")).isEqualTo("retention_cleanup");
    }
}
