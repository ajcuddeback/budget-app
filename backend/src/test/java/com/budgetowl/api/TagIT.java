package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Free-form tags on transactions (#96, docs/features/transactions.md rules 20–23), over real HTTP
 * against real PostgreSQL. A tag labels a row and never moves money.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TagIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static String date() {
        return today().toString();
    }

    private static String month() {
        return YearMonth.from(today()).toString();
    }

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // --------------------------------------------------------------------------- tagging

    @Test
    void naming_a_tag_creates_it_once_whatever_its_case_and_spacing() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID first = createTransaction(household.owner(), account, date(), "-10.00", null);
        UUID second = createTransaction(household.owner(), account, date(), "-20.00", null);

        ApiResponse tagged =
                tag(household.owner(), first, "\"Holiday 2026\"", "\"  holiday 2026 \"");
        tag(household.owner(), second, "\"HOLIDAY 2026\"");

        assertThat(tagNames(read(tagged))).containsExactly("Holiday 2026");
        JsonNode tags = read(household.owner().get("/api/tags")).get("content");
        assertThat(tags).hasSize(1);
        assertThat(tags.get(0).get("name").asString()).isEqualTo("Holiday 2026");
        assertThat(tags.get(0).get("transactionCount").asLong()).isEqualTo(2);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("70.0000");
    }

    @Test
    void a_name_java_and_postgresql_lower_differently_still_finds_its_tag() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID first = createTransaction(household.owner(), account, date(), "-10.00", null);
        UUID second = createTransaction(household.owner(), account, date(), "-20.00", null);
        tag(household.owner(), first, "\"ΟΔΟΣ\"");

        // Java lowers this final capital sigma to ς, PostgreSQL to σ, and the unique index is
        // PostgreSQL's: matched in Java, the same name again would find nothing and link nothing.
        ApiResponse tagged = tag(household.owner(), second, "\"ΟΔΟΣ\"");

        assertThat(tagNames(read(tagged))).containsExactly("ΟΔΟΣ");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tags", Long.class)).isOne();
    }

    @Test
    void a_new_transaction_can_carry_tags() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-10.00\",\"tags\":[\"Work\",\"Claimable\"]}"
                                        .formatted(account, date()));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(tagNames(JSON.readTree(created.body()))).containsExactly("Claimable", "Work");
    }

    @Test
    void an_empty_list_takes_every_tag_off_and_an_edit_that_does_not_mention_tags_keeps_them() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        tag(household.owner(), row, "\"Work\"");

        ApiResponse noted =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"note\":\"lunch\"}"
                                        .formatted(versionOf(household.owner(), row)));
        ApiResponse cleared = tag(household.owner(), row);

        assertThat(tagNames(read(noted))).containsExactly("Work");
        assertThat(tagNames(read(cleared))).isEmpty();
        assertThat(
                        read(household.owner().get("/api/tags"))
                                .get("content")
                                .get(0)
                                .get("transactionCount")
                                .asLong())
                .as("the tag outlives its last use, so it can be chosen again")
                .isZero();
    }

    @Test
    void tagging_moves_the_version_so_a_stale_edit_is_refused() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        long seen = versionOf(household.owner(), row);

        tag(household.owner(), row, "\"Work\"");
        ApiResponse stale =
                household
                        .member()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"tags\":[\"Home\"]}".formatted(seen));

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("stale-version");
    }

    @Test
    void a_bad_name_is_refused() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);

        assertThat(tag(household.owner(), row, "\"   \"").status()).isEqualTo(400);
        assertThat(tag(household.owner(), row, "\"" + "x".repeat(41) + "\"").status())
                .isEqualTo(400);
        assertThat(tag(household.owner(), row, "\"a,b\"").status()).isEqualTo(400);
        assertThat(tag(household.owner(), row, "\"tab\\there\"").status()).isEqualTo(400);
        assertThat(tag(household.owner(), row, "\"" + "x".repeat(40) + "\"").status())
                .isEqualTo(200);
    }

    @Test
    void ten_tags_on_one_transaction_is_the_most() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);

        ApiResponse ten = tag(household.owner(), row, names(10));
        ApiResponse eleven = tag(household.owner(), row, names(11));

        assertThat(ten.status()).as(ten.body()).isEqualTo(200);
        assertThat(eleven.status()).isEqualTo(400);
        assertThat(tagNames(read(household.owner().get("/api/transactions/" + row)))).hasSize(10);
    }

    @Test
    void a_household_holds_two_hundred_tags_and_can_still_reuse_one() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        for (int i = 0; i < 200; i++) {
            jdbc.update(
                    "INSERT INTO tags (id, household_id, name) VALUES (?, ?, ?)",
                    UUID.randomUUID(),
                    householdId,
                    "tag " + i);
        }

        ApiResponse full = tag(household.owner(), row, "\"one more\"");
        ApiResponse reused = tag(household.owner(), row, "\"TAG 7\"");

        assertThat(full.status()).isEqualTo(409);
        assertThat(full.stringField("code")).isEqualTo("tag-limit-reached");
        assertThat(reused.status()).as(reused.body()).isEqualTo(200);
    }

    @Test
    void two_people_naming_the_same_new_tag_at_once_get_one_tag() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID first = createTransaction(household.owner(), account, date(), "-10.00", null);
        UUID second = createTransaction(household.owner(), account, date(), "-20.00", null);
        long firstVersion = versionOf(household.owner(), first);
        long secondVersion = versionOf(household.owner(), second);
        CountDownLatch go = new CountDownLatch(1);

        List<ApiResponse> answers = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<ApiResponse> a =
                    pool.submit(
                            () -> {
                                go.await();
                                return household
                                        .owner()
                                        .patch(
                                                "/api/transactions/" + first,
                                                "{\"version\":%d,\"tags\":[\"Race\"]}"
                                                        .formatted(firstVersion));
                            });
            Future<ApiResponse> b =
                    pool.submit(
                            () -> {
                                go.await();
                                return household
                                        .member()
                                        .patch(
                                                "/api/transactions/" + second,
                                                "{\"version\":%d,\"tags\":[\"race\"]}"
                                                        .formatted(secondVersion));
                            });
            go.countDown();
            answers.add(a.get());
            answers.add(b.get());
        }

        assertThat(answers)
                .allSatisfy(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(200));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tags", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transaction_tags", Long.class))
                .isEqualTo(2);
    }

    @Test
    void two_people_each_adding_a_new_tag_at_the_cap_cannot_both_get_one() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID first = createTransaction(household.owner(), account, date(), "-10.00", null);
        UUID second = createTransaction(household.owner(), account, date(), "-20.00", null);
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        for (int i = 0; i < 199; i++) {
            jdbc.update(
                    "INSERT INTO tags (id, household_id, name) VALUES (?, ?, ?)",
                    UUID.randomUUID(),
                    householdId,
                    "tag " + i);
        }
        long firstVersion = versionOf(household.owner(), first);
        long secondVersion = versionOf(household.owner(), second);
        CountDownLatch go = new CountDownLatch(1);

        List<ApiResponse> answers = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<ApiResponse> a =
                    pool.submit(
                            () -> {
                                go.await();
                                return household
                                        .owner()
                                        .patch(
                                                "/api/transactions/" + first,
                                                "{\"version\":%d,\"tags\":[\"Paris\"]}"
                                                        .formatted(firstVersion));
                            });
            Future<ApiResponse> b =
                    pool.submit(
                            () -> {
                                go.await();
                                return household
                                        .member()
                                        .patch(
                                                "/api/transactions/" + second,
                                                "{\"version\":%d,\"tags\":[\"Rome\"]}"
                                                        .formatted(secondVersion));
                            });
            go.countDown();
            answers.add(a.get());
            answers.add(b.get());
        }

        assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(200, 409);
        assertThat(answers)
                .filteredOn(answer -> answer.status() == 409)
                .allSatisfy(
                        answer ->
                                assertThat(answer.stringField("code"))
                                        .isEqualTo("tag-limit-reached"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tags", Long.class)).isEqualTo(200);
    }

    // ------------------------------------------------------------- rename, merge, delete

    @Test
    void renaming_a_tag_renames_it_everywhere_and_refuses_a_name_already_taken() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        tag(household.owner(), row, "\"Hols\"", "\"Work\"");
        UUID hols = tagId(household.owner(), "Hols");

        ApiResponse renamed =
                household.owner().patch("/api/tags/" + hols, "{\"name\":\" Holiday \"}");
        ApiResponse taken = household.owner().patch("/api/tags/" + hols, "{\"name\":\"work\"}");
        ApiResponse recased =
                household.owner().patch("/api/tags/" + hols, "{\"name\":\"HOLIDAY\"}");

        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        assertThat(renamed.stringField("name")).isEqualTo("Holiday");
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.stringField("code")).isEqualTo("tag-name-taken");
        assertThat(recased.status()).as("a tag may change only its own case").isEqualTo(200);
        assertThat(tagNames(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("HOLIDAY", "Work");
    }

    @Test
    void merging_moves_every_row_onto_the_other_tag_without_doubling_up() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID both = createTransaction(household.owner(), account, date(), "-10.00", null);
        UUID onlyHols = createTransaction(household.owner(), account, date(), "-20.00", null);
        tag(household.owner(), both, "\"Hols\"", "\"Holiday\"");
        tag(household.owner(), onlyHols, "\"Hols\"");
        UUID hols = tagId(household.owner(), "Hols");
        UUID holiday = tagId(household.owner(), "Holiday");
        UUID untouched = createTransaction(household.owner(), account, date(), "-5.00", null);
        tag(household.owner(), untouched, "\"Holiday\"");
        long bothBefore = versionOf(household.owner(), both);
        long onlyHolsBefore = versionOf(household.owner(), onlyHols);
        long untouchedBefore = versionOf(household.owner(), untouched);

        ApiResponse merged =
                household
                        .owner()
                        .post(
                                "/api/tags/" + hols + "/merge",
                                "{\"intoTagId\":\"%s\"}".formatted(holiday));
        ApiResponse self =
                household
                        .owner()
                        .post(
                                "/api/tags/" + holiday + "/merge",
                                "{\"intoTagId\":\"%s\"}".formatted(holiday));

        assertThat(merged.status()).as(merged.body()).isEqualTo(200);
        assertThat(merged.numberField("transactionCount")).isEqualTo(3);
        assertThat(self.status()).isEqualTo(422);
        assertThat(self.stringField("code")).isEqualTo("tag-merge-self");
        assertThat(tagNames(read(household.owner().get("/api/transactions/" + both))))
                .containsExactly("Holiday");
        assertThat(tagNames(read(household.owner().get("/api/transactions/" + onlyHols))))
                .containsExactly("Holiday");
        assertThat(household.owner().patch("/api/tags/" + hols, "{\"name\":\"x\"}").status())
                .isEqualTo(404);
        assertThat(versionOf(household.owner(), both))
                .as("a merged row's tags changed, so a stale edit of it is refused")
                .isGreaterThan(bothBefore);
        assertThat(versionOf(household.owner(), onlyHols)).isGreaterThan(onlyHolsBefore);
        assertThat(versionOf(household.owner(), untouched))
                .as("a row that only carried the tag merged into is not touched")
                .isEqualTo(untouchedBefore);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("65.0000");
    }

    @Test
    void deleting_a_tag_takes_it_off_every_row_and_moves_no_money() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        tag(household.owner(), row, "\"Work\"");
        long before = versionOf(household.owner(), row);

        assertThat(
                        household
                                .owner()
                                .delete("/api/tags/" + tagId(household.owner(), "Work"))
                                .status())
                .isEqualTo(204);

        assertThat(tagNames(read(household.owner().get("/api/transactions/" + row)))).isEmpty();
        assertThat(read(household.owner().get("/api/tags")).get("content")).isEmpty();
        assertThat(versionOf(household.owner(), row))
                .as("its tags changed, so a stale edit of it is refused")
                .isGreaterThan(before);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("90.0000");
    }

    @Test
    void deleting_a_tagged_transaction_leaves_the_tag() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        tag(household.owner(), row, "\"Work\"");

        assertThat(household.owner().delete("/api/transactions/" + row).status()).isEqualTo(204);

        JsonNode tags = read(household.owner().get("/api/tags")).get("content");
        assertThat(tags).hasSize(1);
        assertThat(tags.get(0).get("transactionCount").asLong()).isZero();
    }

    // ------------------------------------------------------------------ who may touch tags

    @Test
    void a_viewer_may_read_tags_but_never_change_them() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-10.00", null);
        tag(household.owner(), row, "\"Work\"", "\"Home\"");
        UUID work = tagId(household.owner(), "Work");
        UUID home = tagId(household.owner(), "Home");

        assertThat(household.viewer().get("/api/tags").status()).isEqualTo(200);
        assertThat(household.viewer().patch("/api/tags/" + work, "{\"name\":\"Job\"}").status())
                .isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .post(
                                        "/api/tags/" + work + "/merge",
                                        "{\"intoTagId\":\"%s\"}".formatted(home))
                                .status())
                .isEqualTo(403);
        assertThat(household.viewer().delete("/api/tags/" + work).status()).isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .patch(
                                        "/api/transactions/" + row,
                                        "{\"version\":%d,\"tags\":[]}"
                                                .formatted(versionOf(household.owner(), row)))
                                .status())
                .isEqualTo(403);
        assertThat(tagNames(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("Home", "Work");
    }

    @Test
    void another_households_tag_is_not_found_on_every_route() {
        Household household = seedHousehold();
        UUID ours =
                createTransaction(
                        household.owner(),
                        createAccount(household.owner(), "Current", null),
                        date(),
                        "-10.00",
                        null);
        tag(household.owner(), ours, "\"Work\"");
        UUID work = tagId(household.owner(), "Work");
        UUID theirs = seedAnotherHouseholdsTag();

        assertThat(household.owner().patch("/api/tags/" + theirs, "{\"name\":\"Mine\"}").status())
                .isEqualTo(404);
        assertThat(household.owner().delete("/api/tags/" + theirs).status()).isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/tags/" + theirs + "/merge",
                                        "{\"intoTagId\":\"%s\"}".formatted(work))
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/tags/" + work + "/merge",
                                        "{\"intoTagId\":\"%s\"}".formatted(theirs))
                                .status())
                .isEqualTo(404);
        assertThat(household.owner().get("/api/transactions?tagId=" + theirs).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/reports/spending-by-category?from=%s&to=%s&tagId=%s"
                                                .formatted(month(), month(), theirs))
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/reports/income-and-spending?from=%s&to=%s&tagId=%s"
                                                .formatted(month(), month(), theirs))
                                .status())
                .isEqualTo(404);
        for (String report : List.of("spending-by-category", "income-and-spending")) {
            assertThat(
                            household
                                    .owner()
                                    .getAccepting(
                                            "/api/reports/%s?from=%s&to=%s&tagId=%s"
                                                    .formatted(report, month(), month(), theirs),
                                            "text/csv")
                                    .status())
                    .as(report + " as CSV")
                    .isEqualTo(404);
        }
        assertThat(read(household.owner().get("/api/tags")).get("content")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT name FROM tags WHERE id = ?", String.class, theirs))
                .isEqualTo("Secret");
    }

    // ------------------------------------------------------------ filtering and totals

    @Test
    void the_ledger_filters_by_tag_and_totals_every_page_not_only_this_one() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        for (int i = 0; i < 3; i++) {
            UUID row = createTransaction(household.owner(), account, date(), "-10.25", null);
            tag(household.owner(), row, "\"Work\"");
        }
        UUID refund = createTransaction(household.owner(), account, date(), "5.00", null);
        tag(household.owner(), refund, "\"Work\"");
        createTransaction(household.owner(), account, date(), "-99.00", null);
        UUID work = tagId(household.owner(), "Work");

        JsonNode page = read(household.owner().get("/api/transactions?tagId=" + work + "&size=2"));
        JsonNode untagged = read(household.owner().get("/api/transactions"));

        assertThat(page.get("content")).hasSize(2);
        assertThat(page.get("totalElements").asLong()).isEqualTo(4);
        assertThat(page.get("tagTotal").asString()).isEqualTo("-25.7500");
        assertThat(page.get("tagTotalCurrency").asString()).isEqualTo("GBP");
        assertThat(untagged.get("tagTotal").isNull()).as("no tag, no total").isTrue();
    }

    @Test
    void a_tag_across_two_currencies_has_no_single_total() {
        Household household = seedHousehold();
        UUID pounds = createAccount(household.owner(), "Current", null);
        ApiResponse euroAccount =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                "{\"name\":\"Euro\",\"lastFour\":null,\"type\":\"CHECKING\",\"currency\":\"EUR\",\"openingBalance\":\"0\"}");
        UUID euros = UUID.fromString(euroAccount.stringField("id"));
        tag(
                household.owner(),
                createTransaction(household.owner(), pounds, date(), "-10.00", null),
                "\"Trip\"");
        tag(
                household.owner(),
                createTransaction(household.owner(), euros, date(), "-10.00", null),
                "\"Trip\"");

        JsonNode page =
                read(
                        household
                                .owner()
                                .get(
                                        "/api/transactions?tagId="
                                                + tagId(household.owner(), "Trip")));

        assertThat(page.get("totalElements").asLong()).isEqualTo(2);
        assertThat(page.get("tagTotal").isNull())
                .as("pounds and euros are never added together (ADR-0022)")
                .isTrue();
    }

    @Test
    void reports_can_be_narrowed_to_one_tag() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID tagged =
                createTransaction(
                        household.owner(),
                        account,
                        date(),
                        "-30.00",
                        seededCategoryId("Groceries"));
        tag(household.owner(), tagged, "\"Trip\"");
        createTransaction(
                household.owner(), account, date(), "-70.00", seededCategoryId("Groceries"));
        UUID trip = tagId(household.owner(), "Trip");

        JsonNode spending =
                read(
                        household
                                .owner()
                                .get(
                                        "/api/reports/spending-by-category?from=%s&to=%s&tagId=%s"
                                                .formatted(month(), month(), trip)));
        JsonNode month =
                read(
                        household
                                .owner()
                                .get(
                                        "/api/reports/income-and-spending?from=%s&to=%s&tagId=%s"
                                                .formatted(month(), month(), trip)));

        assertThat(spending.get("currencies").get(0).get("spending").asString())
                .isEqualTo("30.0000");
        assertThat(month.get("currencies").get(0).get("months").get(0).get("spending").asString())
                .isEqualTo("30.0000");
        assertThat(month.get("currencies").get(0).get("transactionCount").asLong()).isOne();
    }

    @Test
    void a_tag_that_does_not_exist_is_not_found_rather_than_an_empty_ledger() {
        Household household = seedHousehold();

        assertThat(household.owner().get("/api/transactions?tagId=" + UUID.randomUUID()).status())
                .isEqualTo(404);
    }

    @Test
    void with_no_tags_yet_the_list_is_empty() {
        Household household = seedHousehold();

        JsonNode tags = read(household.owner().get("/api/tags"));

        assertThat(tags.get("content")).isEmpty();
        assertThat(tags.get("totalElements").asLong()).isZero();
    }

    // --------------------------------------------------------------------------- helpers

    private static ApiResponse tag(ApiClient client, UUID row, String... quotedNames) {
        return client.patch(
                "/api/transactions/" + row,
                "{\"version\":%d,\"tags\":[%s]}"
                        .formatted(versionOf(client, row), String.join(",", quotedNames)));
    }

    private static String[] names(int count) {
        return IntStream.range(0, count).mapToObj(i -> "\"t" + i + "\"").toArray(String[]::new);
    }

    private static UUID tagId(ApiClient client, String name) {
        for (JsonNode tag : read(client.get("/api/tags")).get("content")) {
            if (tag.get("name").asString().equals(name)) {
                return UUID.fromString(tag.get("id").asString());
            }
        }
        throw new AssertionError("no tag " + name);
    }

    private static List<String> tagNames(JsonNode row) {
        List<String> names = new ArrayList<>();
        row.get("tags").forEach(tag -> names.add(tag.get("name").asString()));
        return names.stream().sorted().collect(Collectors.toList());
    }

    private static long versionOf(ApiClient client, UUID row) {
        return client.get("/api/transactions/" + row).numberField("version");
    }

    private static String balanceOf(ApiClient client, UUID account) {
        return client.get("/api/accounts/" + account).stringField("balance");
    }

    /** A second household with one tag, by plain SQL; see AccountCrossHouseholdIT for why. */
    private UUID seedAnotherHouseholdsTag() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID tag = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency) VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO tags (id, household_id, name) VALUES (?, ?, 'Secret')",
                                    tag,
                                    household);
                        });
        return tag;
    }

    private static JsonNode read(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }
}
