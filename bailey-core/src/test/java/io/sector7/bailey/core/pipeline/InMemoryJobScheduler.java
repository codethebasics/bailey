package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.port.JobScheduler;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

final class InMemoryJobScheduler implements JobScheduler {

    record ScheduledJob(String jobType, Instant runAt, Map<String, Object> data) {}

    private final Map<String, ScheduledJob> jobsById = new LinkedHashMap<>();

    @Override
    public void scheduleOrReschedule(String jobId, String jobType, Instant runAt, Map<String, Object> data) {
        jobsById.put(jobId, new ScheduledJob(jobType, runAt, Map.copyOf(data)));
    }

    @Override
    public void schedule(String jobType, Instant runAt, Map<String, Object> data) {
        jobsById.put(jobType + "-" + jobsById.size(), new ScheduledJob(jobType, runAt, Map.copyOf(data)));
    }

    Map<String, ScheduledJob> scheduledJobs() {
        return Map.copyOf(jobsById);
    }
}
