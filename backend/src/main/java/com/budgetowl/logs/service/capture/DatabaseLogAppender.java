package com.budgetowl.logs.service.capture;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import com.budgetowl.logs.domain.CorrelationIds;
import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogRedactor;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.domain.Severity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hands every log event to a bounded queue and writes them to the database in batches, on a thread
 * of its own (docs/features/logs.md rule 3, ADR-0090).
 *
 * <p><b>Never blocks the thread that logged.</b> {@link #append} takes a snapshot of the event and
 * offers it; a full queue or an event past the rate cap is <b>dropped and counted</b>, and so is a
 * batch the database refuses. A log line is never worth a request waiting.
 *
 * <p><b>No recursion.</b> The writer's own events (the JDBC driver's, the pool's, this class's) are
 * never captured: they would feed themselves.
 *
 * <p>Redaction and the caps run on the writer thread, after the snapshot, so a request pays for
 * formatting its message and nothing more.
 */
public final class DatabaseLogAppender extends UnsynchronizedAppenderBase<ILoggingEvent> {

    /** Events waiting to be written. Bounded, so a flood costs memory once and never again. */
    static final int QUEUE_CAPACITY = 5_000;

    /** Rows in one insert. */
    static final int BATCH_SIZE = 500;

    /** The log feature's own loggers: its audit lines are never rate-limited. */
    static final String AUDIT_LOGGERS = "com.budgetowl.logs.";

    /**
     * At most this many events a second are kept in each budget (below Warn, and Warn and above);
     * the rest are counted as dropped.
     */
    static final int EVENTS_PER_SECOND = 200;

    /** A raw message is cut to this before it waits in the queue, bounding the queue's memory. */
    static final int RAW_MESSAGE_CAP = 3_000;

    private static final long SECOND = TimeUnit.SECONDS.toNanos(1);

    private static final Logger log = LoggerFactory.getLogger(DatabaseLogAppender.class);

    /** The event as it was when logged, before anything slow is done with it. */
    record Captured(
            Instant at,
            String level,
            String logger,
            String thread,
            String message,
            String exception,
            String correlationId,
            String householdId) {}

    private final LogSink sink;
    private final LongSupplier nanoTime;
    private final BlockingQueue<Captured> queue;
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong stored = new AtomicLong();
    private final Window ordinary;
    private final Window serious;
    private final long flushEveryMillis;

    private volatile Thread writer;
    private volatile boolean stopping;

    public DatabaseLogAppender(LogSink sink) {
        this(sink, System::nanoTime, QUEUE_CAPACITY, 1_000);
    }

    DatabaseLogAppender(
            LogSink sink, LongSupplier nanoTime, int queueCapacity, long flushEveryMillis) {
        this.sink = Objects.requireNonNull(sink, "sink");
        this.nanoTime = nanoTime;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.flushEveryMillis = flushEveryMillis;
        this.ordinary = new Window(nanoTime.getAsLong());
        this.serious = new Window(nanoTime.getAsLong());
        setName("BUDGETOWL_DATABASE");
    }

    /** Events dropped since start: a full queue, the rate cap, or a batch the database refused. */
    public long droppedSinceStart() {
        return dropped.get();
    }

    /** Events written since start. */
    public long storedSinceStart() {
        return stored.get();
    }

    @Override
    public void start() {
        if (isStarted()) {
            return;
        }
        stopping = false;
        Thread thread = new Thread(this::writeUntilStopped, "log-store");
        thread.setDaemon(true);
        writer = thread;
        super.start();
        thread.start();
    }

    /** Writes what is queued, then stops. Waits at most a few seconds for the database. */
    @Override
    public void stop() {
        if (!isStarted()) {
            return;
        }
        super.stop();
        stopping = true;
        Thread thread = writer;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(TimeUnit.SECONDS.toMillis(5));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (Thread.currentThread() == writer || stopping) {
            return;
        }
        if (!withinRate(event)) {
            dropped.incrementAndGet();
            return;
        }
        Captured captured;
        try {
            captured = capture(event);
        } catch (RuntimeException unreadable) {
            // A message whose argument threw in toString: Logback has already printed it to the
            // console, and one lost row is the right price for never failing the caller.
            dropped.incrementAndGet();
            return;
        }
        if (!queue.offer(captured)) {
            dropped.incrementAndGet();
        }
    }

    /**
     * Three budgets, so one kind of line cannot crowd out another: Info and below, Warn and above,
     * and the log's own audit lines (who changed a level, who downloaded), which are never limited.
     * A caller sending refused requests fills the Warn budget, not the audit trail's.
     */
    private boolean withinRate(ILoggingEvent event) {
        String logger = event.getLoggerName();
        if (logger != null && logger.startsWith(AUDIT_LOGGERS)) {
            return true;
        }
        return event.getLevel().isGreaterOrEqual(Level.WARN)
                ? serious.allows(nanoTime.getAsLong())
                : ordinary.allows(nanoTime.getAsLong());
    }

    /** A fixed one-second window: cheap, lock-free, and a burst can never exceed two windows. */
    private static final class Window {

        private final AtomicLong start;
        private final AtomicLong count = new AtomicLong();

        Window(long now) {
            this.start = new AtomicLong(now);
        }

        boolean allows(long now) {
            long began = start.get();
            if (now - began >= SECOND && start.compareAndSet(began, now)) {
                count.set(0);
            }
            return count.incrementAndGet() <= EVENTS_PER_SECOND;
        }
    }

    private static Captured capture(ILoggingEvent event) {
        String message = event.getFormattedMessage();
        // Cut at a word, never through a token: redaction runs on the writer thread, later.
        message = LogRedactor.cutBeforeRedacting(message, RAW_MESSAGE_CAP);
        Map<String, String> mdc = event.getMDCPropertyMap();
        return new Captured(
                event.getInstant(),
                event.getLevel().toString(),
                event.getLoggerName(),
                event.getThreadName(),
                message == null ? "" : message,
                ExceptionSummary.of(event.getThrowableProxy()),
                mdc == null ? null : mdc.get(CorrelationIds.MDC_KEY),
                mdc == null ? null : mdc.get(CorrelationIds.HOUSEHOLD_MDC_KEY));
    }

    private void writeUntilStopped() {
        long lastDropped = 0;
        long lastWarned = nanoTime.getAsLong();
        List<Captured> batch = new ArrayList<>(BATCH_SIZE);
        while (true) {
            batch.clear();
            boolean interrupted = false;
            try {
                Captured first = queue.poll(flushEveryMillis, TimeUnit.MILLISECONDS);
                if (first != null) {
                    batch.add(first);
                }
            } catch (InterruptedException stop) {
                interrupted = true;
            }
            queue.drainTo(batch, BATCH_SIZE - batch.size());
            if (!batch.isEmpty()) {
                write(batch);
            }
            if (interrupted || stopping) {
                drainRemaining(batch);
                return;
            }
            long now = nanoTime.getAsLong();
            long droppedNow = dropped.get();
            if (droppedNow > lastDropped && now - lastWarned >= 60 * SECOND) {
                // To the console only: this thread's own events are never captured.
                log.warn("log store skipped {} events since start", droppedNow);
                lastDropped = droppedNow;
                lastWarned = now;
            }
        }
    }

    private void drainRemaining(List<Captured> batch) {
        while (true) {
            batch.clear();
            queue.drainTo(batch, BATCH_SIZE);
            if (batch.isEmpty()) {
                return;
            }
            write(batch);
        }
    }

    private void write(List<Captured> batch) {
        List<LogRow> rows = new ArrayList<>(batch.size());
        for (Captured captured : batch) {
            LogRow row = toRow(captured);
            if (row == null) {
                dropped.incrementAndGet();
            } else {
                rows.add(row);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        try {
            sink.write(rows);
            stored.addAndGet(rows.size());
        } catch (RuntimeException refused) {
            dropped.addAndGet(rows.size());
            // The type only: a database message can quote the row it refused.
            log.warn("log store could not write a batch type={}", refused.getClass().getName());
        }
    }

    /** Redacted, capped and checked; null when the event cannot be stored at all. */
    static LogRow toRow(Captured captured) {
        Severity level = Severity.fromLogback(captured.level()).orElse(null);
        if (level == null || captured.at() == null) {
            return null;
        }
        String logger = captured.logger() == null ? "" : captured.logger();
        String exception = captured.exception();
        return new LogRow(
                UUID.randomUUID(),
                captured.at(),
                level,
                LogArea.of(logger),
                LogRedactor.cap(logger, LogRow.MAXIMUM_LOGGER),
                LogRedactor.cap(
                        LogRedactor.redact(captured.thread() == null ? "" : captured.thread()),
                        LogRow.MAXIMUM_THREAD),
                LogRedactor.cap(LogRedactor.redact(captured.message()), LogRow.MAXIMUM_MESSAGE),
                exception == null
                        ? null
                        : LogRedactor.cap(LogRedactor.redact(exception), LogRow.MAXIMUM_EXCEPTION),
                CorrelationIds.isValid(captured.correlationId()) ? captured.correlationId() : null,
                householdOf(captured.householdId()));
    }

    private static UUID householdOf(String text) {
        if (text == null || text.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }
}
