package io.sector7.bailey.core.port;

import java.time.Instant;
import java.util.Map;

public interface JobScheduler {

    /** Agenda um job com id deterministico; uma nova chamada com o mesmo id reagenda (debounce). */
    void scheduleOrReschedule(String jobId, String jobType, Instant runAt, Map<String, Object> data);

    void schedule(String jobType, Instant runAt, Map<String, Object> data);
}
