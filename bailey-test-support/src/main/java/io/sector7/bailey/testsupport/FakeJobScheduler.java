package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.port.JobScheduler;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JobScheduler em memoria: jobs com id (debounce) sobrescrevem o anterior; jobs avulsos acumulam. */
public class FakeJobScheduler implements JobScheduler {

    public record ScheduledJob(String jobType, Instant runAt, Map<String, Object> data) {}

    private final Map<String, ScheduledJob> jobsById = new LinkedHashMap<>();
    private final List<ScheduledJob> oneOffJobs = new ArrayList<>();

    @Override
    public void scheduleOrReschedule(String jobId, String jobType, Instant runAt, Map<String, Object> data) {
        jobsById.put(jobId, new ScheduledJob(jobType, runAt, Map.copyOf(data)));
    }

    @Override
    public void schedule(String jobType, Instant runAt, Map<String, Object> data) {
        oneOffJobs.add(new ScheduledJob(jobType, runAt, Map.copyOf(data)));
    }

    public Map<String, ScheduledJob> scheduledJobs() {
        return Map.copyOf(jobsById);
    }

    public List<ScheduledJob> oneOffJobs() {
        return List.copyOf(oneOffJobs);
    }
}
