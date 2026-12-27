package com.budgetowl.logs.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * At most one download of the stored log at a time on this instance (docs/features/logs.md): a
 * second is refused {@code 409 log-export-busy} rather than queued. A download reads up to 5,000
 * rows and holds a connection while it streams them; a burst of them should not hold every one.
 *
 * <p>A pass is taken before the response starts and given back when the body has been written, or
 * failed. Should a body never run at all (the client gone before it began), the pass lapses after
 * {@link #LEASE}, so a lost one cannot block downloads until a restart.
 */
@Component
public class LogExportGate {

    /** Far longer than a 5,000-row download takes; only a pass nobody returned lasts this long. */
    static final Duration LEASE = Duration.ofMinutes(5);

    /** Given back once, by whichever ends the download. */
    public final class Pass implements AutoCloseable {

        private final Instant taken;

        private Pass(Instant taken) {
            this.taken = taken;
        }

        @Override
        public void close() {
            held.compareAndSet(this, null);
        }
    }

    private final AtomicReference<Pass> held = new AtomicReference<>();
    private final Clock clock;

    public LogExportGate(Clock clock) {
        this.clock = clock;
    }

    /** A pass, or empty while another download holds one that has not lapsed. */
    public Optional<Pass> tryEnter() {
        Instant now = clock.instant();
        Pass mine = new Pass(now);
        while (true) {
            Pass current = held.get();
            if (current != null && current.taken.plus(LEASE).isAfter(now)) {
                return Optional.empty();
            }
            if (held.compareAndSet(current, mine)) {
                return Optional.of(mine);
            }
        }
    }
}
