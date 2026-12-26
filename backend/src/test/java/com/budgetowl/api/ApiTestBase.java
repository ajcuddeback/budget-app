package com.budgetowl.api;

import com.budgetowl.asset.service.VinLookupRateLimiter;
import com.budgetowl.auth.service.AuthRateLimiter;
import com.budgetowl.calendar.service.CalendarFeedRateLimiter;
import com.budgetowl.config.FastPasswordHashing;
import com.budgetowl.debt.service.TermsSolveRateLimiter;
import com.budgetowl.imports.service.ImportRateLimiter;
import com.budgetowl.instance.service.MetaRateLimiter;
import com.budgetowl.planner.service.ComparisonRateLimiter;
import com.budgetowl.smoke.PostgresTestBase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The application, over real HTTP, against a real PostgreSQL.
 *
 * <p>Deliberately not {@code MockMvc}: every control this feature depends on lives in the filter
 * chain — the entry point that turns "not authenticated" into {@code 401}, CSRF, the bearer filter,
 * the session cookie's attributes. A servlet simulation can be configured to pass while the real
 * chain fails, and this is the one feature where that would matter most.
 *
 * <p>Two things are overridden, both to make the suite runnable rather than to make it pass:
 * BCrypt's cost, because a 250ms hash per login turns this into a suite nobody runs ({@link
 * FastPasswordHashing}, since configuration cannot lower it); and the session cookie's {@code
 * Secure} flag, because the tests speak plain HTTP. {@code
 * TransportIT.givesTheBrowserASessionCookieABrowserCanDefend} asserts the shipped default is the
 * opposite.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(FastPasswordHashing.class)
public abstract class ApiTestBase extends PostgresTestBase {

    protected static final String OWNER_EMAIL = "ada@example.com";
    protected static final String MEMBER_EMAIL = "grace@example.com";
    protected static final String VIEWER_EMAIL = "alan@example.com";
    protected static final String OUTSIDER_EMAIL = "edsger@example.com";

    /** Long enough for the policy, and containing "example" so no secret scanner has to guess. */
    protected static final String OWNER_SECRET = "ada-example-passphrase";

    protected static final String MEMBER_SECRET = "grace-example-passphrase";
    protected static final String VIEWER_SECRET = "alan-example-passphrase";

    @LocalServerPort private int port;

    @Autowired private DataSource dataSource;

    /**
     * The rate limiter is in memory and one instance serves the whole application context, which
     * the whole suite shares. Without this, a test that deliberately triggers backoff would lock
     * the loopback address for every test that ran after it.
     */
    @Autowired private AuthRateLimiter rateLimiter;

    /**
     * The solve endpoint's limiter, for the same reason: it is in memory and one instance serves
     * the whole shared context, so {@code DebtLimitsIT} deliberately exhausting it would leave
     * every later test's solve refused with a {@code 429}.
     */
    @Autowired private TermsSolveRateLimiter solveRateLimiter;

    /** File import's limiter, for the same reason (slice 12). */
    @Autowired private ImportRateLimiter importRateLimiter;

    /** {@code GET /api/meta}'s limiter, for the same reason (slice 15): {@code MetaIT} fills it. */
    @Autowired private MetaRateLimiter metaRateLimiter;

    /** The planner's comparison limiter, for the same reason: {@code PlannerLimitsIT} fills it. */
    @Autowired private ComparisonRateLimiter comparisonRateLimiter;

    /** The VIN lookup's per-member limit, for the same reason: {@code VehicleIT} fills it. */
    @Autowired private VinLookupRateLimiter vinLookupRateLimiter;

    /** The calendar feed's limiter, for the same reason: {@code CalendarFeedIT} fills it. */
    @Autowired private CalendarFeedRateLimiter calendarFeedRateLimiter;

    protected JdbcTemplate jdbc;

    @BeforeEach
    void resetDatabase() {
        rateLimiter.clearAll();
        jdbc = new JdbcTemplate(dataSource);
        solveRateLimiter.clearAll();
        importRateLimiter.clearAll();
        metaRateLimiter.clearAll();
        comparisonRateLimiter.clearAll();
        vinLookupRateLimiter.clearAll();
        calendarFeedRateLimiter.clearAll();
        jdbc.execute(
                """
                TRUNCATE debt_payments, debts, payoff_plan_snapshots, payoff_plans,
                         envelope_entries, envelopes, transactions, payees, categories, accounts,
                         household_invitations,
                         auth_tokens, household_members, households, users,
                         spring_session_attributes, spring_session, metal_prices, metal_price_readings,
                         security_prices, security_price_candidates,
                         house_price_index_values, house_price_index_places
                RESTART IDENTITY CASCADE
                """);
        // instance_settings is a singleton row that V6 inserts, so it survives the TRUNCATE above
        // and has to be put back by hand. The three oidc_* TEXT columns were missing from this
        // list: a test that configured a provider left its issuer, client id and CLIENT SECRET in
        // the database for every test after it. That made "this instance has no OIDC configured"
        // depend on the order the suite happened to run in, and left a credential sitting in the
        // database for the rest of the run. Found while writing AdminIT.
        jdbc.update(
                """
                UPDATE instance_settings
                   SET setup_completed_at = NULL,
                       registration_open = false,
                       password_login_enabled = true,
                       oidc_enabled = false,
                       oidc_issuer_uri = NULL,
                       oidc_client_id = NULL,
                       oidc_client_secret = NULL,
                       oidc_provisioning_enabled = false,
                       oidc_owner_login_at = NULL,
                       metal_prices_enabled = false,
                       security_prices_enabled = false,
                       house_price_index_enabled = false,
                       vin_lookup_enabled = false,
                       notifications_enabled = false,
                       notifications_lan_hosts = '{}',
                       calendar_feeds_enabled = false,
                       bank_connections_enabled = false,
                       time_zone = NULL,
                       version = 0
                 WHERE id = 1
                """);
        jdbc.update(
                "UPDATE house_price_index_refresh SET tried_at = NULL, loaded_at = NULL,"
                        + " due_at = NULL WHERE id = 1");
    }

    /**
     * Gives every debt and bill that has no terms yet its undated first row, from its columns: what
     * {@code V49} does for an install that predates it (ADR-0056). For a test that inserts a row
     * around the application, which writes the first row itself.
     */
    protected void backfillTerms() {
        jdbc.update(
                """
                INSERT INTO debt_terms (id, household_id, debt_id, effective_month, apr,
                                        minimum_payment, payment, months_left, payoff_month,
                                        original_term_months, escrow_per_payment,
                                        insurance_per_payment, fees_per_payment, extra_per_month)
                SELECT gen_random_uuid(), household_id, id, NULL, apr, minimum_payment, payment,
                       months_left, payoff_month, original_term_months, escrow_per_payment,
                       insurance_per_payment, fees_per_payment, extra_per_month
                  FROM debts d
                 WHERE NOT EXISTS (SELECT 1 FROM debt_terms t WHERE t.debt_id = d.id)
                """);
        jdbc.update(
                """
                INSERT INTO bill_terms (id, household_id, bill_id, effective_from, expected_amount,
                                        amount_varies, tolerance)
                SELECT gen_random_uuid(), household_id, id, NULL, expected_amount, amount_varies,
                       tolerance
                  FROM bills b
                 WHERE NOT EXISTS (SELECT 1 FROM bill_terms t WHERE t.bill_id = b.id)
                """);
    }

    protected String baseUrl() {
        return "http://localhost:" + port;
    }

    /** A caller with no credentials of any kind. */
    protected ApiClient anonymous() {
        return new ApiClient(baseUrl());
    }

    /** A caller that has fetched a CSRF token, as a browser would before its first POST. */
    protected ApiClient browser() {
        ApiClient client = anonymous();
        client.get("/api/setup/status");
        return client;
    }

    // ----------------------------------------------------------------------------- fixtures

    /**
     * The household every authorization test needs: an owner, a member and a viewer, each created
     * the way a real one would be — setup for the first, invitations for the other two.
     */
    protected Household seedHousehold() {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        acceptInvitation(invite(owner, MEMBER_EMAIL, "MEMBER"), "Grace", MEMBER_SECRET);
        acceptInvitation(invite(owner, VIEWER_EMAIL, "VIEWER"), "Alan", VIEWER_SECRET);
        return new Household(
                owner, signIn(MEMBER_EMAIL, MEMBER_SECRET), signIn(VIEWER_EMAIL, VIEWER_SECRET));
    }

    protected ApiResponse createFirstUser() {
        return browser()
                .post(
                        "/api/setup/first-user",
                        """
                        {"email":"%s","displayName":"Ada","password":"%s",
                         "householdName":"Ada and Grace","baseCurrency":"GBP"}
                        """
                                .formatted(OWNER_EMAIL, OWNER_SECRET));
    }

    protected ApiClient signIn(String email, String secret) {
        ApiClient client = browser();
        ApiResponse response =
                client.post(
                        "/api/auth/login",
                        """
                        {"email":"%s","password":"%s"}
                        """
                                .formatted(email, secret));
        if (response.status() != 200) {
            throw new AssertionError("could not sign " + email + " in: " + response.body());
        }
        return client;
    }

    /**
     * @return the bearer token, which exists only in this response
     */
    protected String issueToken(String email, String secret, String deviceLabel) {
        ApiResponse response =
                anonymous()
                        .post(
                                "/api/auth/token",
                                """
                                {"email":"%s","password":"%s","deviceLabel":"%s"}
                                """
                                        .formatted(email, secret, deviceLabel));
        if (response.status() != 201) {
            throw new AssertionError("could not issue a token: " + response.body());
        }
        return response.stringField("token");
    }

    protected ApiClient mobile(String email, String secret, String deviceLabel) {
        return anonymous().withBearerToken(issueToken(email, secret, deviceLabel));
    }

    /**
     * @return the invitation token, which exists only in this response
     */
    protected String invite(ApiClient owner, String email, String role) {
        ApiResponse response =
                owner.post(
                        "/api/households/current/invitations",
                        """
                        {"email":"%s","role":"%s"}
                        """
                                .formatted(email, role));
        if (response.status() != 201) {
            throw new AssertionError("could not invite " + email + ": " + response.body());
        }
        return response.stringField("token");
    }

    protected ApiResponse acceptInvitation(String token, String displayName, String secret) {
        return browser()
                .post(
                        "/api/invitations/" + token + "/accept",
                        """
                        {"displayName":"%s","password":"%s"}
                        """
                                .formatted(displayName, secret));
    }

    /**
     * An account, created the way a real one is — through the API, as a caller who may write.
     *
     * @return its id, which is the only thing a test needs from it
     */
    protected UUID createAccount(ApiClient client, String name, String lastFour) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","lastFour":%s,"type":"CHECKING","currency":"GBP",
                         "openingBalance":"100.0000"}
                        """
                                .formatted(
                                        name, lastFour == null ? "null" : "\"" + lastFour + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /**
     * A category, created through the API.
     *
     * @param parentId null for a top-level category
     * @return its id
     */
    protected UUID createCategory(ApiClient client, String name, String kind, UUID parentId) {
        ApiResponse response =
                client.post(
                        "/api/categories",
                        """
                        {"name":"%s","kind":%s,"parentId":%s}
                        """
                                .formatted(
                                        name,
                                        kind == null ? "null" : "\"" + kind + "\"",
                                        parentId == null ? "null" : "\"" + parentId + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a category: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /**
     * One of the categories every household is seeded with at setup, by name.
     *
     * <p>Read straight from the database rather than through the list endpoint: a test that wants a
     * category to file a transaction under should not also be exercising the listing, or it fails
     * for two unrelated reasons at once.
     */
    protected UUID seededCategoryId(String name) {
        return jdbc.queryForObject(
                "SELECT id FROM categories WHERE lower(name) = lower(?)", UUID.class, name);
    }

    /**
     * A transaction, created through the API as a caller who may write.
     *
     * @param amount a signed decimal string — negative is money leaving the account
     * @return its id
     */
    protected UUID createTransaction(
            ApiClient client, UUID accountId, String date, String amount, UUID categoryId) {
        ApiResponse response =
                client.post(
                        "/api/transactions",
                        """
                        {"accountId":"%s","date":"%s","amount":"%s","categoryId":%s}
                        """
                                .formatted(
                                        accountId,
                                        date,
                                        amount,
                                        categoryId == null ? "null" : "\"" + categoryId + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a transaction: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /**
     * A debt, created through the API as a caller who may write.
     *
     * <p>Only the fields every debt needs: a name, a kind, a balance and the date it was true, a
     * rate and a minimum. The rate alone is enough — the payment comes from the plan, or falls back
     * to the minimum — which is exactly what onboarding's three fields capture.
     *
     * @param billId the bill whose occurrence pays this minimum, or null. The only thing that keeps
     *     a minimum from being counted in both Bills &amp; Income and the debt plan
     * @return its id
     */
    protected UUID createDebt(
            ApiClient client,
            String name,
            String balance,
            String apr,
            String minimumPayment,
            UUID billId) {
        ApiResponse response =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"CREDIT_CARD","balance":"%s","balanceDate":"%s",
                         "apr":"%s","minimumPayment":"%s","billId":%s}
                        """
                                .formatted(
                                        name,
                                        balance,
                                        LocalDate.now(ZoneOffset.UTC),
                                        apr,
                                        minimumPayment,
                                        billId == null ? "null" : "\"" + billId + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a debt: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /**
     * An account's balance as the API reports it ({@code GET /api/accounts/{id}}), the figure a
     * person sees. Non-negotiable #13: a money-movement test asserts this, not only the plan item.
     * Compare with {@code isEqualByComparingTo}: the wire carries four decimal places.
     */
    protected static BigDecimal accountBalance(ApiClient client, UUID accountId) {
        ApiResponse response = client.get("/api/accounts/" + accountId);
        if (response.status() != 200) {
            throw new AssertionError(
                    "could not read account " + accountId + ": " + response.body());
        }
        return new BigDecimal(response.stringField("balance"));
    }

    protected UUID membershipIdOf(String email) {
        return jdbc.queryForObject(
                """
                SELECT m.id FROM household_members m JOIN users u ON u.id = m.user_id
                 WHERE u.email = CAST(? AS citext)
                """,
                UUID.class,
                email);
    }

    protected UUID userIdOf(String email) {
        return jdbc.queryForObject(
                "SELECT id FROM users WHERE email = CAST(? AS citext)", UUID.class, email);
    }

    /**
     * Waits until a backend is waiting on a lock that {@code holder} holds: the request under test,
     * blocked. Scoped to the holder's own process id, so a lock waiter anywhere else in the
     * database cannot satisfy it.
     */
    protected void awaitABackendBlockedBy(java.sql.Connection holder) throws Exception {
        int pid;
        try (java.sql.PreparedStatement select =
                        holder.prepareStatement("SELECT pg_backend_pid()");
                java.sql.ResultSet row = select.executeQuery()) {
            row.next();
            pid = row.getInt(1);
        }
        for (int poll = 0; poll < 200; poll++) {
            Long waiting =
                    jdbc.queryForObject(
                            "SELECT count(*) FROM pg_stat_activity"
                                    + " WHERE ? = ANY(pg_blocking_pids(pid))",
                            Long.class,
                            pid);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("nothing ever waited on the held row");
    }

    /**
     * Takes one row's lock on {@code gate}, an open transaction of the test's own, so requests that
     * need the row queue behind it in the order they arrive. The table name is a literal from a
     * test.
     */
    protected static void holdRow(java.sql.Connection gate, String table, UUID id)
            throws java.sql.SQLException {
        try (java.sql.PreparedStatement select =
                gate.prepareStatement("SELECT id FROM " + table + " WHERE id = ? FOR UPDATE")) {
            select.setObject(1, id);
            select.executeQuery().close();
        }
    }

    /**
     * Waits until {@code count} backends are waiting on the gate, directly or in the queue behind
     * it: a second waiter for one row waits on the first waiter, not on the row's holder.
     */
    protected void awaitBackendsBlockedBy(java.sql.Connection gate, int count) throws Exception {
        int pid = pidOf(gate);
        for (int poll = 0; poll < 200; poll++) {
            Long waiting =
                    jdbc.queryForObject(
                            """
                            WITH RECURSIVE queued(pid) AS (
                                SELECT pid FROM pg_stat_activity
                                 WHERE ? = ANY(pg_blocking_pids(pid))
                                UNION
                                SELECT a.pid FROM pg_stat_activity a, queued q
                                 WHERE q.pid = ANY(pg_blocking_pids(a.pid)))
                            SELECT count(*) FROM queued
                            """,
                            Long.class,
                            pid);
            if (waiting != null && waiting >= count) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(count + " requests never waited on the gate");
    }

    /**
     * Waits until the request has answered, or is waiting on a lock held by someone other than the
     * gate — the request the gate is holding up.
     */
    protected void awaitDoneOrBlockedBehindAnother(
            java.util.concurrent.Future<ApiResponse> request, java.sql.Connection gate)
            throws Exception {
        int pid = pidOf(gate);
        for (int poll = 0; poll < 200; poll++) {
            if (request.isDone()) {
                return;
            }
            Long waiting =
                    jdbc.queryForObject(
                            "SELECT count(*) FROM pg_stat_activity"
                                    + " WHERE cardinality(pg_blocking_pids(pid)) > 0"
                                    + " AND NOT ? = ANY(pg_blocking_pids(pid))",
                            Long.class,
                            pid);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the request neither answered nor waited");
    }

    private static int pidOf(java.sql.Connection connection) throws java.sql.SQLException {
        try (java.sql.PreparedStatement select =
                        connection.prepareStatement("SELECT pg_backend_pid()");
                java.sql.ResultSet row = select.executeQuery()) {
            row.next();
            return row.getInt(1);
        }
    }

    /** The three roles, each signed in. */
    protected record Household(ApiClient owner, ApiClient member, ApiClient viewer) {}
}
