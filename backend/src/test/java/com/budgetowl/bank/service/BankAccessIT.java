package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.BankPairRoutes;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** Who may do what, on both transports (controls C1, C2 and C20). */
class BankAccessIT extends BankTestBase {

    private record Call(String method, String path, String body) {}

    private static List<Call> ownerCalls(UUID connection, UUID link) {
        String base = "/api/bank-connections";
        String token = "{\"setupToken\":\"" + TOKEN + "\"}";
        return List.of(
                new Call("POST", base + "/acknowledgement", "{\"textVersion\":1}"),
                new Call("POST", base, token),
                new Call("PUT", base + "/" + connection + "/credential", token),
                new Call("POST", base + "/" + connection + "/provider-accounts", "{}"),
                new Call("PUT", base + "/" + connection + "/links", "{\"links\":[]}"),
                new Call("POST", base + "/" + connection + "/resume", "{}"),
                new Call(
                        "PATCH",
                        "/api/bank-account-links/" + link,
                        "{\"syncFrom\":\"2026-01-01\"}"),
                new Call("DELETE", "/api/bank-account-links/" + link, null),
                new Call("DELETE", "/api/bank-loan-links/" + link, null),
                new Call("DELETE", base + "/" + connection, null));
    }

    private static List<Call> writerCalls(UUID connection, UUID link, UUID match) {
        List<Call> calls =
                new java.util.ArrayList<>(
                        List.of(
                                new Call(
                                        "POST",
                                        "/api/bank-connections/" + connection + "/sync",
                                        "{}"),
                                new Call(
                                        "POST",
                                        "/api/bank-matches/" + match + "/answer",
                                        "{\"answer\":\"SKIP\",\"matchToken\":\"x\"}"),
                                new Call(
                                        "DELETE",
                                        "/api/bank-account-links/" + link + "/unreadable-rows",
                                        null)));
        // The matcher's writes (ADR-0082), from the one list of its routes.
        calls.addAll(pairWrites(match));
        return List.copyOf(calls);
    }

    private static List<Call> pairWrites(UUID id) {
        return BankPairRoutes.everyRoute(id, id).stream()
                .filter(BankPairRoutes.Route::write)
                .map(route -> new Call(route.method(), route.path(), route.body()))
                .toList();
    }

    private static ApiResponse send(ApiClient client, Call call) {
        return client.send(call.method(), call.path(), call.body());
    }

    @Test
    void refusesEveryOwnerActionToAMemberAndAViewer() {
        Household home = seedHousehold();
        for (Call call : ownerCalls(UUID.randomUUID(), UUID.randomUUID())) {
            assertThat(send(home.member(), call).status()).as("%s", call).isEqualTo(403);
            assertThat(send(home.viewer(), call).status()).as("%s", call).isEqualTo(403);
        }
        assertThat(FAKE.requests).isEmpty();
    }

    @Test
    void refusesAViewerSyncNowAndAnswers() {
        Household home = seedHousehold();
        for (Call call : writerCalls(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())) {
            assertThat(send(home.viewer(), call).status()).as("%s", call).isEqualTo(403);
        }
    }

    @Test
    void answersNotFoundForAnIdThatIsNotTheHouseholds() {
        Household home = seedHousehold();
        acknowledge(home.owner());
        UUID unknown = UUID.randomUUID();
        List<Call> calls =
                List.of(
                        new Call(
                                "PUT",
                                "/api/bank-connections/" + unknown + "/credential",
                                "{\"setupToken\":\"" + TOKEN + "\"}"),
                        new Call(
                                "POST",
                                "/api/bank-connections/" + unknown + "/provider-accounts",
                                "{}"),
                        new Call(
                                "PUT",
                                "/api/bank-connections/" + unknown + "/links",
                                "{\"links\":[]}"),
                        new Call("POST", "/api/bank-connections/" + unknown + "/resume", "{}"),
                        new Call("POST", "/api/bank-connections/" + unknown + "/sync", "{}"),
                        new Call(
                                "PATCH",
                                "/api/bank-account-links/" + unknown,
                                "{\"syncFrom\":\"2026-01-01\"}"),
                        new Call("DELETE", "/api/bank-account-links/" + unknown, null),
                        new Call("DELETE", "/api/bank-loan-links/" + unknown, null),
                        new Call(
                                "POST",
                                "/api/bank-matches/" + unknown + "/answer",
                                "{\"answer\":\"SKIP\",\"matchToken\":\"x\"}"),
                        new Call("DELETE", "/api/bank-connections/" + unknown, null),
                        new Call("GET", "/api/accounts/" + unknown + "/bank-gap", null));
        for (Call call : calls) {
            assertThat(send(home.owner(), call).status()).as("%s", call).isEqualTo(404);
        }
        // Every matcher write names a pair or a row; dismissing skips one that is not there.
        for (Call call : pairWrites(unknown)) {
            int expected = call.path().endsWith("/dismiss") ? 204 : 404;
            assertThat(send(home.owner(), call).status()).as("%s", call).isEqualTo(expected);
        }
        assertThat(FAKE.requests).isEmpty();
    }

    /**
     * An instance holds one household (ADR-0026), so "another household's account" is an id that is
     * not this one's; the composite key is what would refuse it if there were two.
     */
    @Test
    void refusesAForeignAccountIdInABodyAndTiesLinksToTheirHousehold() {
        Household home = seedHousehold();
        bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        ApiResponse refused = save(home.owner(), connection, link("b1", UUID.randomUUID(), null));

        assertThat(refused.status()).isEqualTo(404);
        assertThat(count("bank_account_links")).isZero();
        UUID account = createAccount(home.owner(), "Checking", null);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bank_account_links (id, household_id,"
                                                + " connection_id, account_id,"
                                                + " provider_account_hash, bank_name,"
                                                + " account_name, sync_from)"
                                                + " SELECT gen_random_uuid(), gen_random_uuid(),"
                                                + " id, ?, repeat('a', 64), 'b', 'a',"
                                                + " DATE '2026-01-01' FROM bank_connections",
                                        account))
                .isInstanceOf(DataIntegrityViolationException.class);
        for (String key :
                List.of("fk_bank_account_links_account", "fk_bank_account_links_connection")) {
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT pg_get_constraintdef(oid) FROM pg_constraint"
                                            + " WHERE conname = ?",
                                    String.class,
                                    key))
                    .contains("household_id");
        }
    }

    @Test
    void refusesEveryWriteWithoutACsrfToken() {
        Household home = seedHousehold();
        UUID id = UUID.randomUUID();
        ApiClient forged = signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken();
        for (Call call : ownerCalls(id, id)) {
            assertThat(send(forged, call).status()).as("%s", call).isEqualTo(403);
        }
        for (Call call : writerCalls(id, id, id)) {
            assertThat(send(forged, call).status()).as("%s", call).isEqualTo(403);
        }
        assertThat(FAKE.requests).isEmpty();
    }

    @Test
    void behavesTheSameForAPhoneToken() {
        Household home = seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-1.00", "Shop");

        UUID connection = connectAndLink(phone, "b1", account);

        assertThat(accountBalance(phone, account)).isEqualByComparingTo("99.00");
        assertThat(syncNow(viewerPhone, connection).status()).isEqualTo(403);
        ok(syncNow(phone, connection));
        ok(viewerPhone.get("/api/bank-matches"));
        // Why a balance differs (#166) is read on the bearer path too, by any member.
        ok(viewerPhone.get("/api/accounts/" + account + "/bank-gap"));
        ok(phone.get("/api/accounts/" + account + "/bank-gap"));
        assertThat(anonymous().get("/api/accounts/" + account + "/bank-gap").status())
                .isEqualTo(401);
        assertThat(viewerPhone.delete("/api/bank-connections/" + connection).status())
                .isEqualTo(403);
        assertThat(phone.delete("/api/bank-connections/" + connection).status()).isEqualTo(204);
        assertThat(anonymous().get("/api/bank-connections").status()).isEqualTo(401);
    }

    @Test
    void showsEventsToTheInstanceAdministratorOnly() {
        Household home = seedHousehold();
        ok(
                home.owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"OWNER\"}"));
        ApiClient secondOwner = signIn(MEMBER_EMAIL, MEMBER_SECRET);

        ApiResponse refused = secondOwner.get("/api/admin/bank-connections/events");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("not-instance-admin");
        assertThat(home.viewer().get("/api/admin/bank-connections/events").status()).isEqualTo(403);
        ok(home.owner().get("/api/admin/bank-connections/events"));
    }
}
