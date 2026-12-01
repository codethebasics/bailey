package io.sector7.bailey.adapters.scheduler.dbscheduler;

import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.exceptions.TaskInstanceNotFoundException;
import com.github.kagkarlsson.scheduler.task.TaskInstance;
import com.github.kagkarlsson.scheduler.task.TaskInstanceId;
import io.sector7.bailey.core.port.JobScheduler;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * JobScheduler sobre db-scheduler (ARCHITECTURE.md secao 8), contra a
 * tabela scheduled_tasks criada por V5__scheduled_tasks_schema.sql
 * (bailey-app). So agenda/reagenda - nao registra handlers nem executa
 * jobs; isso e responsabilidade de quem compoe um
 * com.github.kagkarlsson.scheduler.Scheduler de verdade (fora de escopo
 * deste item, ver docs/IMPLEMENTATION_CHECKLIST.md).
 *
 * <p>{@code scheduleOrReschedule} tenta {@code reschedule} primeiro
 * (atualiza horario/dado se o job ja existe); se nao existir, o cliente
 * lanca {@link TaskInstanceNotFoundException} (confirmado contra um
 * Postgres real, nao documentado explicitamente) e cai para
 * {@code schedule}. db-scheduler nao tem uma operacao unica de upsert.
 */
public final class DbSchedulerJobScheduler implements JobScheduler {

    private final SchedulerClient client;

    public DbSchedulerJobScheduler(SchedulerClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    @Override
    public void scheduleOrReschedule(String jobId, String jobType, Instant runAt, Map<String, Object> data) {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(jobType, "jobType");
        Objects.requireNonNull(runAt, "runAt");
        Objects.requireNonNull(data, "data");

        TaskInstanceId id = TaskInstanceId.of(jobType, jobId);
        try {
            client.reschedule(id, runAt, data);
        } catch (TaskInstanceNotFoundException notFoundYet) {
            client.schedule(new TaskInstance<>(jobType, jobId, data), runAt);
        }
    }

    @Override
    public void schedule(String jobType, Instant runAt, Map<String, Object> data) {
        Objects.requireNonNull(jobType, "jobType");
        Objects.requireNonNull(runAt, "runAt");
        Objects.requireNonNull(data, "data");

        client.schedule(new TaskInstance<>(jobType, UUID.randomUUID().toString(), data), runAt);
    }
}
