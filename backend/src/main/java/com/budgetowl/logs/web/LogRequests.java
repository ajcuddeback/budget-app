package com.budgetowl.logs.web;

import com.budgetowl.logs.domain.Severity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Request bodies for Admin → Logs (docs/features/logs.md, API). Validated at the edge. */
final class LogRequests {

    private LogRequests() {}

    /** {@code PATCH /api/admin/logs/settings}. */
    record UpdateLogSettingsRequest(
            @NotNull @Min(1) @Max(90) Integer retentionDays, @NotNull @Min(0) Long version) {}

    /**
     * {@code PUT /api/admin/logs/levels/{area}}. {@code durationHours} applies to Debug and Trace
     * only, and is ignored for the quieter levels; omitted, it is 24.
     */
    record SetLogLevelRequest(@NotNull Severity level, @Min(1) @Max(72) Integer durationHours) {}
}
