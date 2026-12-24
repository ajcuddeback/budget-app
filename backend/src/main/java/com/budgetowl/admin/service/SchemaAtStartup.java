package com.budgetowl.admin.service;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * The schema's last applied migration, as Flyway left it when this server started.
 *
 * <p><b>Recorded at start-up because the runtime cannot read it later</b>, and should not be able
 * to. {@code V10} revokes every privilege on {@code flyway_schema_history} from the application
 * role, so that the process Flyway validates cannot make the schema's history lie about itself
 * (ADR-0030). Migrations only ever run at start-up, so what Flyway reported then is what is true
 * now. Nothing here needs the table again.
 */
@Component
public class SchemaAtStartup {

    /**
     * @param version the last applied migration's version, e.g. {@code "69"}
     * @param description its description, from its file name
     * @param appliedAt when it was applied, which is in an earlier start-up unless {@code
     *     appliedThisStart} is above zero
     * @param appliedThisStart how many migrations this start-up applied
     */
    public record Schema(
            String version, String description, Instant appliedAt, int appliedThisStart) {}

    private final AtomicReference<Schema> recorded = new AtomicReference<>();

    /** Called once, by the migration strategy, after Flyway has migrated. */
    public void record(Schema schema) {
        recorded.set(schema);
    }

    /** Empty when Flyway did not run through the strategy, which the page says. */
    public Optional<Schema> schema() {
        return Optional.ofNullable(recorded.get());
    }
}
