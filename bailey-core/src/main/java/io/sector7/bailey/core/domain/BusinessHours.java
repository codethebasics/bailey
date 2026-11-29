package io.sector7.bailey.core.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** ARCHITECTURE.md secao 14 (`business_hours`). */
public record BusinessHours(
        ZoneId timezone,
        Map<DayOfWeek, List<TimeRange>> schedule,
        OffHoursBehavior offHoursBehavior,
        String offHoursNotice
) {

    public BusinessHours {
        Objects.requireNonNull(timezone, "timezone");
        Objects.requireNonNull(offHoursBehavior, "offHoursBehavior");
        Objects.requireNonNull(offHoursNotice, "offHoursNotice");
        schedule = Map.copyOf(schedule);
    }

    public boolean isOpenAt(Instant instant) {
        ZonedDateTime local = instant.atZone(timezone);
        List<TimeRange> ranges = schedule.getOrDefault(local.getDayOfWeek(), List.of());
        return ranges.stream().anyMatch(range -> range.contains(local.toLocalTime()));
    }
}
