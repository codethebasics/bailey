package io.sector7.bailey.testsupport;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FakeJobSchedulerTest {

    @Test
    void scheduleOrRescheduleOverwritesTheSameJobId() {
        FakeJobScheduler scheduler = new FakeJobScheduler();
        Instant first = Instant.parse("2026-11-29T12:00:00Z");
        Instant rescheduled = Instant.parse("2026-11-29T12:00:06Z");

        scheduler.scheduleOrReschedule("debounce-conv-1", "buffer", first, Map.of());
        scheduler.scheduleOrReschedule("debounce-conv-1", "buffer", rescheduled, Map.of());

        assertThat(scheduler.scheduledJobs()).hasSize(1);
        assertThat(scheduler.scheduledJobs().get("debounce-conv-1").runAt()).isEqualTo(rescheduled);
    }

    @Test
    void scheduleAddsAOneOffJob() {
        FakeJobScheduler scheduler = new FakeJobScheduler();

        scheduler.schedule("outbox-delivery", Instant.parse("2026-11-29T12:00:00Z"), Map.of("eventId", "1"));

        assertThat(scheduler.oneOffJobs()).hasSize(1);
        assertThat(scheduler.oneOffJobs().get(0).jobType()).isEqualTo("outbox-delivery");
    }
}
