package com.budgetowl.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.idempotency.web.Idempotent;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pins which handlers are retry-safe (ADR-0063, "Which endpoints are covered").
 *
 * <p>Taking {@code @Idempotent} off a money route fails here, naming the route; marking a new one
 * fails too, until it is added below and to the ADR's table with a {@code Retry.twice} test that
 * asserts the account balance. The set is read from the compiled controllers, so it is exactly what
 * {@code IdempotencyInterceptor} sees.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IdempotentRoutesTest {

    /** ADR-0063's table, plus the two investment writes (#99) that are marked in code. */
    private static final Set<String> RETRY_SAFE =
            Set.of(
                    "POST /api/transactions",
                    "POST /api/transfers",
                    "POST /api/envelopes/{id}/entries",
                    "POST /api/goals/{id}/contributions",
                    "PUT /api/income/{id}/paychecks/{payDate}",
                    "PUT /api/bills/{id}/occurrences/{dueDate}",
                    "POST /api/debts/{id}/payments",
                    "POST /api/accounts/{id}/card-payments",
                    "POST /api/card-payments",
                    "POST /api/card-payments/from-row/{transactionId}",
                    "POST /api/bill-matches/claims/{occurrenceId}/no",
                    "POST /api/bill-matches/held/{occurrenceId}/record",
                    "POST /api/accounts/{id}/card-charges",
                    "POST /api/accounts/{id}/cash-back",
                    "POST /api/assets",
                    "POST /api/assets/{id}/metal-entries",
                    "POST /api/assets/{id}/sale",
                    "POST /api/check-ins/{week}/complete",
                    "POST /api/accounts",
                    "POST /api/debts",
                    "POST /api/accounts/{id}/debt",
                    // 0.10.1, ADR-0092: a hand-kept card debt follows its card, creating a debt.
                    "POST /api/debts/{id}/follow-card",
                    "POST /api/debts/{id}/past-balances",
                    "POST /api/accounts/{id}/balance-corrections",
                    "POST /api/bank-matches/{id}/answer",
                    // 0.8.0: matched card payments (ADR-0082) and money moved to or from an
                    // investment (ADR-0079), all in ADR-0063's table.
                    "POST /api/bank-pairs/rows/{transactionId}/answer",
                    "POST /api/bank-pairs/{id}/undo",
                    "POST /api/assets/{id}/moves",
                    // 0.12.0, #212: a bill saving up, its set-aside and its move back.
                    "POST /api/bills/{id}/set-asides",
                    "POST /api/bills/{id}/occurrences/{dueDate}/move-from-savings",
                    // Not in ADR-0063's table: marked in InvestmentController.
                    "POST /api/assets/{id}/positions",
                    "POST /api/assets/{id}/positions/{positionId}/entries");

    /**
     * Writes that are not retry-safe on purpose: ADR-0063, "Deliberately not covered" — a repeat
     * creates nothing a second time or moves no money.
     */
    private static final Set<String> NOT_RETRY_SAFE =
            Set.of(
                    // Not money: sign-in, setup, the household, invitations, preferences.
                    "POST /api/auth/login",
                    "POST /api/auth/logout",
                    "POST /api/auth/password",
                    "POST /api/auth/token",
                    "POST /api/setup/first-user",
                    "PUT /api/households/current",
                    "POST /api/households/current/invitations",
                    "POST /api/invitations/{token}/accept",
                    "POST /api/tips/dismissals",
                    "PUT /api/card-usage/thresholds",
                    "PUT /api/accounts/{accountId}/import-mapping",
                    "PUT /api/accounts/{id}/cash-back-rate",
                    // Reads sent as a POST: previews, solvers, candidates.
                    "POST /api/accounts/{id}/balance-corrections/preview",
                    "POST /api/debts/{id}/payments/preview",
                    "POST /api/debt-terms/solve",
                    "POST /api/goals/projection-preview",
                    "POST /api/goals/{id}/projection-preview",
                    "POST /api/imports/preview",
                    "POST /api/bank-candidates",
                    // Plans and definitions that record no transfer (ADR-0063: creating a goal,
                    // planner changes).
                    "POST /api/bills",
                    "POST /api/income",
                    "POST /api/goals",
                    "POST /api/envelopes",
                    "POST /api/categories",
                    "POST /api/envelopes/{id}/repeat",
                    "POST /api/envelopes/{id}/stop-repeating",
                    "PUT /api/goals/{id}/contribution-plan/{fromPeriod}",
                    "PUT /api/debt-plan",
                    "POST /api/debt-plan/planned-extras",
                    "POST /api/scenarios",
                    "POST /api/scenarios/{id}/changes",
                    "POST /api/scenarios/{id}/changes/{changeId}/apply",
                    // Archive and unarchive: the same state twice.
                    "POST /api/accounts/{id}/archive",
                    "POST /api/accounts/{id}/unarchive",
                    "POST /api/categories/{id}/archive",
                    "POST /api/categories/{id}/unarchive",
                    "POST /api/debts/{id}/archive",
                    "POST /api/debts/{id}/unarchive",
                    "POST /api/envelopes/{id}/archive",
                    "POST /api/envelopes/{id}/unarchive",
                    "POST /api/goals/{id}/archive",
                    "POST /api/goals/{id}/unarchive",
                    // ADR-0063's named exclusions: confirming a balance, value entries, prices,
                    // check-in answers, pairing and splitting, linking an existing row.
                    "POST /api/debts/{id}/balance",
                    "POST /api/assets/{id}/value-entries",
                    "POST /api/assets/{id}/positions/{positionId}/prices",
                    "PUT /api/check-ins/{week}",
                    "PUT /api/check-ins/{week}/answers/{itemKey}",
                    "POST /api/transactions/{id}/pair",
                    "POST /api/transfers/{id}/split",
                    "POST /api/transactions/{id}/plan-link",
                    // Import: a retried commit returns the batch it already made (ADR-0063).
                    "POST /api/imports",
                    // Bank connections: a sync de-duplicates on the bank's own ids (ADR-0066).
                    "POST /api/bank-connections",
                    "POST /api/bank-connections/acknowledgement",
                    "POST /api/bank-connections/{id}/provider-accounts",
                    "POST /api/bank-connections/{id}/resume",
                    "POST /api/bank-connections/{id}/sync",
                    "PUT /api/bank-connections/{id}/credential",
                    "PUT /api/bank-connections/{id}/links",
                    // 0.7.0. Rules file and rename rows and never move money (ADR-0076); an
                    // apply is undone by its run, and a preview is a read.
                    "POST /api/rules",
                    "PUT /api/rules/order",
                    "POST /api/rules/{id}/apply",
                    "POST /api/rules/{id}/apply-preview",
                    "POST /api/rule-runs/{id}/undo",
                    // "Looks like a bill" (#98): a dismissal, and a charge rule naming a bill.
                    "POST /api/bill-suggestions/dismissals",
                    "POST /api/bill-suggestions/links",
                    // A member's own settings and links (ADR-0074, ADR-0075), and a vehicle's
                    // details and its VIN lookup (#151): no money.
                    "POST /api/calendar-feeds",
                    "PUT /api/notification-settings/destination",
                    // 0.8.2 (#184): a member's own "seen up to" mark for New bank rows; a
                    // repeat lands on the same mark.
                    "PUT /api/bank-rows/seen",
                    "POST /api/notification-settings/test",
                    "PUT /api/assets/{id}/vehicle",
                    "POST /api/vin-lookup",
                    // 0.8.2 (ADR-0090): a log level is a setting, not money; a repeat sets the
                    // same level again (its expiry restarts from the repeat).
                    "PUT /api/admin/logs/levels/{area}",
                    // 0.8.2 (ADR-0090): the log download is a read sent as a POST so that CSRF
                    // covers its audit row and its one-at-a-time pass. No money; a repeat is
                    // another download, recorded again, as it should be.
                    "POST /api/admin/logs/export",
                    // 0.8.0. Bills found in bank rows (ADR-0083): a statement name is a
                    // definition, a preview is a read, and marking paid links the bank's own row
                    // to the bill, which a repeat links again to the same state.
                    "POST /api/bills/{billId}/statement-names",
                    "PUT /api/bills/{billId}/statement-names",
                    "POST /api/statement-names/preview",
                    "POST /api/bill-matches/{id}/mark-paid",
                    "POST /api/bill-matches/{id}/not-this-bill",
                    "POST /api/bill-matches/{id}/undo",
                    "POST /api/bill-matches/reviewed",
                    // 0.8.1 (#172): counting a card payment toward a planned extra is a planning
                    // figure that moves no money, and a repeat of the answer is a 409.
                    "POST /api/card-payments/{transferGroupId}/count-extra",
                    // 0.8.1 (#176, G11): No to "Was this a payment to {card}?" remembers the row,
                    // and a repeat is a 409; it moves no money.
                    "POST /api/card-payments/from-row/{transactionId}/not-a-card-payment",
                    // "Yes, that was it" (#176): a claim on a payment; a repeat is the same answer.
                    "POST /api/bill-matches/claims/{occurrenceId}/yes",
                    // "No, leave the debt as is" (the review of 993b8a2f): spends a hold, records
                    // nothing; a repeat is the same answer.
                    "POST /api/bill-matches/held/{occurrenceId}/leave",
                    // Hiding a suggested pair (ADR-0082), and merging one tag into another.
                    "POST /api/bank-pairs/dismiss",
                    "POST /api/tags/{id}/merge",
                    // Filing an existing row as money moved (ADR-0079): the same answer twice.
                    "PUT /api/transactions/{id}/investment-move");

    @Test
    void the_retry_safe_routes_are_exactly_the_ones_adr_0063_lists() {
        Set<String> marked = new TreeSet<>();
        for (Method handler : idempotentHandlers()) {
            marked.addAll(routesOf(handler));
        }

        assertThat(marked)
                .as("routes marked @Idempotent; a change here is a change to ADR-0063's table")
                .containsExactlyInAnyOrderElementsOf(RETRY_SAFE);
    }

    @Test
    void every_retry_safe_handler_is_a_post_or_a_put() {
        Set<String> otherVerbs = new TreeSet<>();
        for (Method handler : idempotentHandlers()) {
            RequestMapping mapping = mappingOf(handler);
            boolean postOrPut =
                    mapping.method().length > 0
                            && Arrays.stream(mapping.method())
                                    .allMatch(
                                            m -> m == RequestMethod.POST || m == RequestMethod.PUT);
            if (!postOrPut) {
                otherVerbs.add(
                        handler.getDeclaringClass().getSimpleName() + "." + handler.getName());
            }
        }

        assertThat(otherVerbs).as("@Idempotent handlers that are not POST or PUT").isEmpty();
    }

    @Test
    void every_other_post_or_put_is_deliberately_not_retry_safe() {
        Set<String> unmarked = new TreeSet<>();
        for (Method handler : handlers()) {
            if (handler.isAnnotationPresent(Idempotent.class)) {
                continue;
            }
            for (String route : routesOf(handler)) {
                if (route.startsWith("POST ") || route.startsWith("PUT ")) {
                    unmarked.add(route);
                }
            }
        }

        assertThat(unmarked)
                .as(
                        "POST and PUT routes without @Idempotent. A new one that records money is"
                                + " marked and added to RETRY_SAFE; one that does not is added to"
                                + " NOT_RETRY_SAFE")
                .containsExactlyInAnyOrderElementsOf(NOT_RETRY_SAFE);
    }

    // ------------------------------------------------------------------------------- helpers

    private static Set<Method> idempotentHandlers() {
        Set<Method> marked = new HashSet<>();
        for (Method handler : handlers()) {
            if (handler.isAnnotationPresent(Idempotent.class)) {
                marked.add(handler);
            }
        }
        assertThat(marked).as("found no @Idempotent handler: the scan is broken").isNotEmpty();
        return marked;
    }

    /** Every handler method on a controller, marked or not. */
    private static Set<Method> handlers() {
        Set<Method> handlers = new HashSet<>();
        for (JavaClass controller :
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("com.budgetowl")) {
            if (!controller.isAnnotatedWith(RestController.class)) {
                continue;
            }
            for (Method method : controller.reflect().getDeclaredMethods()) {
                if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                    handlers.add(method);
                }
            }
        }
        return handlers;
    }

    private static RequestMapping mappingOf(Method handler) {
        RequestMapping mapping =
                AnnotatedElementUtils.findMergedAnnotation(handler, RequestMapping.class);
        assertThat(mapping)
                .as("@Idempotent on a method that is not a handler: " + handler)
                .isNotNull();
        return mapping;
    }

    /** {@code "VERB /full/route"} for each verb and path the handler answers. */
    private static Set<String> routesOf(Method handler) {
        RequestMapping onMethod = mappingOf(handler);
        RequestMapping onClass =
                AnnotatedElementUtils.findMergedAnnotation(
                        handler.getDeclaringClass(), RequestMapping.class);
        String[] prefixes =
                onClass == null || onClass.path().length == 0 ? new String[] {""} : onClass.path();
        String[] paths = onMethod.path().length == 0 ? new String[] {""} : onMethod.path();
        Set<String> routes = new TreeSet<>();
        for (RequestMethod verb : onMethod.method()) {
            for (String prefix : prefixes) {
                for (String path : paths) {
                    routes.add(verb + " " + prefix + path);
                }
            }
        }
        return routes;
    }
}
