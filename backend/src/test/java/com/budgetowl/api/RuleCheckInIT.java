package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * A payee rule the check-in wrote, edited on the Rules screen (#97, transaction-rules.md rule 10):
 * once its match is text, it no longer names the payee, so the check-in stops pre-answering from it
 * and a phone a release behind stops listing it as that payee's rule.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuleCheckInIT extends CheckInTestBase {

    @Test
    void a_check_in_rule_edited_into_a_text_rule_no_longer_names_its_payee() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        ok(complete(owner), 200);
        JsonNode rule = json(ok(owner.get("/api/rules"), 200)).get("content").get(0);
        assertThat(rule.get("payeeId").isNull())
                .as("the check-in's rule names its payee")
                .isFalse();
        String id = rule.get("id").asString();

        ApiResponse edited =
                owner.patch(
                        "/api/rules/" + id,
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"BLUE\",\"categoryId\":\""
                                + rule.get("categoryId").asString()
                                + "\",\"version\":"
                                + rule.get("version").asLong()
                                + "}");

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT payee_id FROM payee_rules WHERE id = ?::uuid",
                                UUID.class,
                                id))
                .as("the edit is stored, not only shown")
                .isNull();
        assertThat(owner.get("/api/payee-rules").body())
                .as("a phone a release behind no longer lists it as the payee's rule")
                .doesNotContain(id);

        at(Instant.parse("2026-08-28T12:00:00Z"));
        spend(owner, canvas.id("northbank"), "2026-08-25", "-6.50", "SQ *BLUE BOTTLE", null);
        JsonNode week = json(ok(owner.get("/api/check-ins/2026-W35"), 200));

        assertThat(week.get("byRule").get("categorized").asInt())
                .as("the check-in pre-answers only from a rule that names the payee")
                .isZero();
        assertThat(step(week, "CATEGORIZE")).isNotNull();
    }
}
