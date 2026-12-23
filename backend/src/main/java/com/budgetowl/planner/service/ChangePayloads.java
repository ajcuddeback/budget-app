package com.budgetowl.planner.service;

import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.schedule.web.ScheduleRequest;
import com.budgetowl.config.CoreConfig;
import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.TargetType;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/**
 * What a scenario change carries, as the planner's own closed request records (ADR-0061).
 *
 * <p>A payload is bound and validated when a change is written, and bound and validated again every
 * time it is read or applied: a row in the database is not trusted because it was valid once. The
 * mapper is strict: an unknown field is refused, a JSON number is refused where an amount belongs
 * (money is a string, ADR-0006), and a decimal is never read through a {@code double}.
 *
 * <p>Amounts keep the live endpoints' shape ({@code ^\d{1,15}(\.\d{1,4})?$}), so a payload that
 * binds here is one the real write method will parse.
 */
final class ChangePayloads {

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private static final String AMOUNT_MESSAGE =
            "must be a non-negative decimal with at most 4 decimal places";

    private static final int NAME_MAX = 60;

    private static final JsonMapper MAPPER = mapper();

    private static JsonMapper mapper() {
        JsonMapper.Builder builder =
                JsonMapper.builder()
                        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
        // The application's own rules, not a copy: a number never becomes text and an integer
        // never becomes an enum's ordinal.
        CoreConfig.refuseCoercion(builder);
        // A date is an ISO string. Jackson's java.time readers also take [2027,1,1] and an epoch
        // number without asking the coercion rules, and neither is what a client means to send.
        builder.addModule(isoStringsOnly());
        return builder.build();
    }

    private static SimpleModule isoStringsOnly() {
        SimpleModule module = new SimpleModule("planner-iso-dates");
        module.addDeserializer(
                LocalDate.class,
                new ValueDeserializer<LocalDate>() {
                    @Override
                    public LocalDate deserialize(
                            JsonParser parser, DeserializationContext context) {
                        LocalDate date = LocalDate.parse(isoText(parser, context, LocalDate.class));
                        return inRange(date.getYear(), context, LocalDate.class) ? date : null;
                    }
                });
        module.addDeserializer(
                YearMonth.class,
                new ValueDeserializer<YearMonth>() {
                    @Override
                    public YearMonth deserialize(
                            JsonParser parser, DeserializationContext context) {
                        YearMonth month =
                                YearMonth.parse(isoText(parser, context, YearMonth.class));
                        return inRange(month.getYear(), context, YearMonth.class) ? month : null;
                    }
                });
        return module;
    }

    /**
     * The years the live writes take ({@link CalendarRange}): {@code +10000-01} parses, and the
     * phone cannot read it back, so it is refused at the edge like any malformed date.
     */
    private static boolean inRange(int year, DeserializationContext context, Class<?> target) {
        if (year < CalendarRange.EARLIEST_YEAR || year > CalendarRange.LATEST_YEAR) {
            context.reportInputMismatch(target, "a date outside the calendar range");
        }
        return true;
    }

    private static String isoText(
            JsonParser parser, DeserializationContext context, Class<?> target) {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return context.reportInputMismatch(target, "a date is an ISO string");
        }
        return parser.getString();
    }

    private ChangePayloads() {}

    /** The shapes a change can carry. */
    sealed interface Payload {}

    /** A new bill, with the last day it falls due if it stops (#85). */
    record BillAdd(
            @NotBlank @Size(max = NAME_MAX) String name,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String expectedAmount,
            @NotNull @Valid ScheduleRequest schedule,
            LocalDate startDate,
            LocalDate endDate)
            implements Payload {

        @Override
        public String toString() {
            return "BillAdd[redacted]";
        }
    }

    /**
     * Fields of a real bill; what is absent follows the real bill. A new amount applies from {@code
     * effectiveFrom} by the real bill's own rule (ADR-0056), or, without one, replaces its dated
     * history as one figure, which is what every payload stored by 0.6 means. {@code endDate} ends
     * the bill on that day (#85).
     */
    record BillEdit(
            @Size(max = NAME_MAX) @Pattern(regexp = ".*\\S.*", message = "must not be blank")
                    String name,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String expectedAmount,
            @Valid ScheduleRequest schedule,
            LocalDate startDate,
            LocalDate effectiveFrom,
            LocalDate endDate)
            implements Payload {

        boolean isEmpty() {
            return name == null
                    && expectedAmount == null
                    && schedule == null
                    && startDate == null
                    && endDate == null;
        }

        @Override
        public String toString() {
            return "BillEdit[redacted]";
        }
    }

    /** A new income source, paid a fixed amount. */
    record IncomeAdd(
            @NotBlank @Size(max = NAME_MAX) String name,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            @NotNull @Valid ScheduleRequest schedule,
            LocalDate startDate)
            implements Payload {

        @Override
        public String toString() {
            return "IncomeAdd[redacted]";
        }
    }

    /**
     * Fields of a real income source. A new amount applies from {@code effectiveFrom}, or from the
     * start when it is absent (ADR-0044).
     */
    record IncomeEdit(
            @Size(max = NAME_MAX) @Pattern(regexp = ".*\\S.*", message = "must not be blank")
                    String name,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            LocalDate effectiveFrom,
            @Valid ScheduleRequest schedule)
            implements Payload {

        boolean isEmpty() {
            return name == null && amount == null && schedule == null;
        }

        @Override
        public String toString() {
            return "IncomeEdit[redacted]";
        }
    }

    /** Retire an income source with its last pay date. */
    record IncomeRemove(@NotNull LocalDate endDate) implements Payload {}

    /** A new envelope in one month. */
    record EnvelopeAdd(
            @NotBlank @Size(max = NAME_MAX) String name,
            @NotNull YearMonth month,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount)
            implements Payload {

        @Override
        public String toString() {
            return "EnvelopeAdd[redacted]";
        }
    }

    /** A real envelope's amount, for its own month. */
    record EnvelopeEdit(@NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount)
            implements Payload {

        @Override
        public String toString() {
            return "EnvelopeEdit[redacted]";
        }
    }

    /** What the debt plan puts towards debt beyond the minimums. */
    record DebtPlanEdit(
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String extraAmount)
            implements Payload {

        @Override
        public String toString() {
            return "DebtPlanEdit[redacted]";
        }
    }

    /**
     * A goal's monthly set-aside from a month on, the body of {@code PUT
     * /api/goals/{id}/contribution-plan/{fromPeriod}} (#136). Zero pauses the goal from that month.
     * Both fields are required: an edit with neither has nothing to say.
     */
    record GoalEdit(
            @NotNull YearMonth fromPeriod,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String monthlyAmount)
            implements Payload {

        @Override
        public String toString() {
            return "GoalEdit[redacted]";
        }
    }

    /** A removal that needs nothing said: retire a bill, delete an envelope. */
    record Nothing() implements Payload {}

    /** The payload record a kind of change on a target type carries, or empty if there is none. */
    static Optional<Class<? extends Payload>> shapeOf(TargetType type, ChangeKind kind) {
        Class<? extends Payload> shape =
                switch (type) {
                    case BILL ->
                            switch (kind) {
                                case ADD -> BillAdd.class;
                                case EDIT -> BillEdit.class;
                                case REMOVE -> Nothing.class;
                            };
                    case INCOME ->
                            switch (kind) {
                                case ADD -> IncomeAdd.class;
                                case EDIT -> IncomeEdit.class;
                                case REMOVE -> IncomeRemove.class;
                            };
                    case ENVELOPE ->
                            switch (kind) {
                                case ADD -> EnvelopeAdd.class;
                                case EDIT -> EnvelopeEdit.class;
                                case REMOVE -> Nothing.class;
                            };
                    case DEBT_PLAN -> kind == ChangeKind.EDIT ? DebtPlanEdit.class : null;
                    // Only a goal's monthly amount from a month: adding or removing a goal is not
                    // something a plan step can say (#136).
                    case GOAL -> kind == ChangeKind.EDIT ? GoalEdit.class : null;
                };
        return Optional.ofNullable(shape);
    }

    /**
     * Binds and validates a payload that a caller is writing.
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code payload} (or {@code
     *     kind} for a combination that does not exist). Never carries the offending text
     */
    static Payload parseForWrite(
            TargetType type, ChangeKind kind, String json, Validator validator) {
        Class<? extends Payload> shape =
                shapeOf(type, kind).orElseThrow(() -> refuse("kind", "no such change"));
        Payload payload;
        try {
            payload = MAPPER.readValue(json, shape);
        } catch (JacksonException unreadable) {
            // The message can quote the rejected text, which may be an amount: not carried.
            throw refuse("payload", "the payload is not a valid " + shape.getSimpleName());
        }
        if (!validator.validate(payload).isEmpty()) {
            throw refuse("payload", "the payload is not valid");
        }
        if (isEmptyEdit(payload)) {
            throw refuse("payload", "an edit changes at least one field");
        }
        if (payload instanceof IncomeEdit edit
                && edit.effectiveFrom() != null
                && edit.amount() == null) {
            throw refuse("payload", "a date the pay takes effect goes with the new amount");
        }
        if (payload instanceof BillEdit edit
                && edit.effectiveFrom() != null
                && edit.expectedAmount() == null) {
            throw refuse("payload", "a date the amount takes effect goes with the new amount");
        }
        if (endsBeforeItStarts(payload)) {
            throw refuse("payload", "a bill cannot end before it starts");
        }
        // The live rule for a schedule's coherence (a monthly one names a day, a weekly one a
        // weekday), so a schedule the real write would refuse is refused here.
        scheduleOf(payload).ifPresent(ScheduleRequest::toRecurrence);
        return payload;
    }

    /**
     * Binds a stored payload; empty when it no longer reads, which is a status and not an error.
     */
    static Optional<Payload> tryRead(
            TargetType type, ChangeKind kind, String json, Validator validator) {
        try {
            return Optional.of(parseForWrite(type, kind, json, validator));
        } catch (InvalidRequestException unreadable) {
            return Optional.empty();
        }
    }

    /** The schedule a payload sets, if it sets one. */
    static Optional<ScheduleRequest> scheduleOf(Payload payload) {
        return switch (payload) {
            case BillAdd add -> Optional.of(add.schedule());
            case BillEdit edit -> Optional.ofNullable(edit.schedule());
            case IncomeAdd add -> Optional.of(add.schedule());
            case IncomeEdit edit -> Optional.ofNullable(edit.schedule());
            default -> Optional.empty();
        };
    }

    /** The live rule (a bill ends on or after its start), where the payload carries both dates. */
    private static boolean endsBeforeItStarts(Payload payload) {
        return switch (payload) {
            case BillAdd add ->
                    add.endDate() != null
                            && add.startDate() != null
                            && add.endDate().isBefore(add.startDate());
            case BillEdit edit ->
                    edit.endDate() != null
                            && edit.startDate() != null
                            && edit.endDate().isBefore(edit.startDate());
            default -> false;
        };
    }

    private static boolean isEmptyEdit(Payload payload) {
        return switch (payload) {
            case BillEdit edit -> edit.isEmpty();
            case IncomeEdit edit -> edit.isEmpty();
            default -> false;
        };
    }

    private static InvalidRequestException refuse(String field, String detail) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
