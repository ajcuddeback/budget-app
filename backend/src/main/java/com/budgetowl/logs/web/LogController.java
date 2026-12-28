package com.budgetowl.logs.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogExportFormat;
import com.budgetowl.logs.domain.LogFilter;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.domain.Severity;
import com.budgetowl.logs.service.LogExportGate;
import com.budgetowl.logs.service.LogSettingsService;
import com.budgetowl.logs.service.LogViewService;
import com.budgetowl.logs.service.LogViewService.LogExport;
import com.budgetowl.logs.web.LogRequests.SetLogLevelRequest;
import com.budgetowl.logs.web.LogRequests.UpdateLogSettingsRequest;
import com.budgetowl.logs.web.LogResponses.LogEntryResponse;
import com.budgetowl.logs.web.LogResponses.LogPageResponse;
import com.budgetowl.logs.web.LogResponses.LogSettingsResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.ObjectMapper;

/**
 * Admin → Logs (docs/features/logs.md, ADR-0090).
 *
 * <p><b>The instance administrator only</b>, enforced in {@link LogViewService} and {@link
 * LogSettingsService} on every call, like the rest of {@code /api/admin} (ADR-0029). A household
 * {@code OWNER} is refused {@code 403 not-instance-admin} like a {@code VIEWER}.
 *
 * <p>Every filter is a typed, bounded parameter. Nothing a request sends reaches SQL but as a bound
 * value, and no request names a logger: a level is set for a {@link LevelScope}, never a name.
 */
@RestController
@RequestMapping("/api/admin/logs")
// Deliberately NOT @Validated: Spring MVC validates constrained @RequestParams natively and
// answers 400 (see ReportController and docs/memory/gotchas.md).
public class LogController {

    static final String CORRELATION_ID = "^[A-Za-z0-9-]{1,64}$";

    /** Set on a download that held fewer rows than matched. */
    static final String TRUNCATED_HEADER = "X-Log-Export-Truncated";

    private static final DateTimeFormatter FILE_DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private final LogViewService view;
    private final LogSettingsService settings;
    private final LogExportGate exports;
    private final ObjectMapper json;
    private final Clock clock;

    public LogController(
            LogViewService view,
            LogSettingsService settings,
            LogExportGate exports,
            ObjectMapper json,
            Clock clock) {
        this.view = view;
        this.settings = settings;
        this.exports = exports;
        this.json = json;
        this.clock = clock;
    }

    @GetMapping
    LogPageResponse search(
            TransportAuthentication caller,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Severity level,
            @RequestParam(required = false) LogArea area,
            @RequestParam(required = false) @Size(min = 1, max = LogFilter.MAXIMUM_TEXT) String q,
            @RequestParam(required = false) @Pattern(regexp = CORRELATION_ID) String correlationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        LogFilter filter = filter(from, to, level, area, q, correlationId);
        return LogPageResponse.of(
                view.search(caller.userId(), filter, page, size), filter.from(), filter.to());
    }

    /**
     * The filtered set as a file, newest first, at most {@value LogViewService#MAXIMUM_EXPORT}
     * rows, <b>streamed</b>: written as the database returns the rows, never held whole. One at a
     * time per instance; a second is {@code 409 log-export-busy}. Recorded before the first byte
     * (who, the format and the size; never the filters).
     *
     * <p><b>A {@code POST}, though it reads</b>: it writes an audit row and takes the one-at-a-time
     * pass, so it is a state change, and the session transport's CSRF check has to cover it. As a
     * {@code GET}, the {@code SameSite=Lax} session cookie rode a cross-site navigation, and a
     * hostile page could make an administrator's browser record downloads, drop a file in their
     * Downloads and hold the pass so their own download was {@code 409}. The filters stay typed
     * query parameters, the same ones the list takes; there is no body.
     */
    @PostMapping("/export")
    ResponseEntity<StreamingResponseBody> export(
            TransportAuthentication caller,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Severity level,
            @RequestParam(required = false) LogArea area,
            @RequestParam(required = false) @Size(min = 1, max = LogFilter.MAXIMUM_TEXT) String q,
            @RequestParam(required = false) @Pattern(regexp = CORRELATION_ID) String correlationId,
            @RequestParam(defaultValue = "TEXT") LogExportFormat format) {
        LogFilter filter = filter(from, to, level, area, q, correlationId);
        // Before the pass: anybody else is 403, and can neither take the pass nor see it is taken.
        view.requireAdministrator(caller.userId());
        LogExportGate.Pass pass =
                exports.tryEnter()
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.LOG_EXPORT_BUSY,
                                                "a download of the logs is already running"));
        LogExport export;
        try {
            export = view.beginExport(caller.userId(), filter, format);
        } catch (RuntimeException refused) {
            pass.close();
            throw refused;
        }
        UUID actorId = caller.userId();
        String date = FILE_DATE.format(clock.instant());
        boolean asJson = format == LogExportFormat.JSON;
        StreamingResponseBody body =
                out -> {
                    try (pass) {
                        write(actorId, filter, asJson, out);
                    }
                };
        MediaType type =
                asJson
                        ? MediaType.APPLICATION_JSON
                        : new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);
        String filename = "budget-owl-logs-" + date + (asJson ? ".json" : ".txt");
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .header(TRUNCATED_HEADER, Boolean.toString(export.truncated()))
                .body(body);
    }

    /** The rows, one text line (and its exception lines) or one JSON element each, as they come. */
    private void write(UUID actorId, LogFilter filter, boolean asJson, OutputStream raw)
            throws IOException {
        OutputStream out = new BufferedOutputStream(raw, 16 * 1024);
        if (asJson) {
            out.write('[');
        }
        boolean[] first = {true};
        try {
            view.streamExport(
                    actorId,
                    filter,
                    row -> {
                        try {
                            if (asJson) {
                                if (!first[0]) {
                                    out.write(',');
                                }
                                out.write(json.writeValueAsBytes(LogEntryResponse.of(row)));
                            } else {
                                out.write(LogText.of(row).getBytes(StandardCharsets.UTF_8));
                            }
                            first[0] = false;
                        } catch (IOException gone) {
                            throw new UncheckedIOException(gone);
                        }
                    });
        } catch (UncheckedIOException gone) {
            throw gone.getCause();
        }
        if (asJson) {
            out.write(']');
        }
        out.flush();
    }

    @GetMapping("/settings")
    LogSettingsResponse settings(TransportAuthentication caller) {
        return LogSettingsResponse.of(settings.settings(caller.userId()), caller.userId());
    }

    @PatchMapping("/settings")
    LogSettingsResponse updateSettings(
            TransportAuthentication caller, @Valid @RequestBody UpdateLogSettingsRequest body) {
        return LogSettingsResponse.of(
                settings.updateRetention(caller.userId(), body.retentionDays(), body.version()),
                caller.userId());
    }

    @PutMapping("/levels/{area}")
    LogSettingsResponse setLevel(
            TransportAuthentication caller,
            @PathVariable LevelScope area,
            @Valid @RequestBody SetLogLevelRequest body) {
        return LogSettingsResponse.of(
                settings.setLevel(caller.userId(), area, body.level(), body.durationHours()),
                caller.userId());
    }

    @GetMapping("/{id}")
    LogEntryResponse entry(TransportAuthentication caller, @PathVariable UUID id) {
        LogRow row = view.entry(caller.userId(), id);
        return LogEntryResponse.of(row);
    }

    /**
     * The window defaults to the last 14 days, and is refused, naming the field, when it is not a
     * forward window of at most 90 days.
     */
    private LogFilter filter(
            Instant from,
            Instant to,
            Severity level,
            LogArea area,
            String q,
            String correlationId) {
        Instant end = to == null ? clock.instant() : to;
        Instant start = from == null ? end.minus(LogFilter.DEFAULT_WINDOW) : from;
        if (!start.isBefore(end)) {
            throw invalid("from");
        }
        if (Duration.between(start, end).compareTo(LogFilter.MAXIMUM_WINDOW) > 0) {
            throw invalid(from == null ? "to" : "from");
        }
        if (q != null && q.isBlank()) {
            throw invalid("q");
        }
        return new LogFilter(start, end, level, area, q, correlationId);
    }

    private static InvalidRequestException invalid(String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "a log filter is out of bounds",
                Map.of("field", field));
    }
}
