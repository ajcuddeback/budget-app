package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Holds {@code GET /api/needs-you/summary} to the reads "Needs you" lists (0.9.0).
 *
 * <p>The summary must count exactly what a person sees when the page opens, so this reads every one
 * of those reads the way the clients do ({@code bank-questions.store.ts}, {@code
 * bill-matches.store.ts}, {@code bank_questions.dart}) and compares field by field. It is called
 * from the tests that build each kind of question through the real flow, so each count is checked
 * against a real one rather than a row this class inserted.
 */
public final class NeedsYouCounts {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private NeedsYouCounts() {}

    /**
     * @return the summary, already checked against the reads
     */
    public static JsonNode assertSummaryMatchesReads(ApiClient client) {
        return assertSummaryMatchesReads(client, null);
    }

    /**
     * @param today the device date sent to both the summary and "Looks like a bill", or null
     */
    public static JsonNode assertSummaryMatchesReads(ApiClient client, String today) {
        String day = today == null ? "" : "?today=" + today;
        JsonNode summary = read(client, "/api/needs-you/summary" + day);
        JsonNode bills = read(client, "/api/bill-matches");
        JsonNode sameOne = read(client, "/api/bank-matches");
        JsonNode pairs = read(client, "/api/bank-pairs");
        JsonNode suggestions = read(client, "/api/bill-suggestions" + day);
        JsonNode uncategorised = read(client, "/api/transactions?uncategorised=true&size=1");

        long asks = 0;
        for (JsonNode waiting : pairs.get("waiting")) {
            if ("ASK".equals(waiting.get("state").asString())) {
                asks++;
            }
        }
        assertThat(summary.get("billAsks").asLong()).isEqualTo(bills.get("asksTotal").asLong());
        assertThat(summary.get("cardExtraAsks").asLong()).isEqualTo(bills.get("cardExtras").size());
        assertThat(summary.get("cardPaymentAsks").asLong())
                .isEqualTo(bills.get("cardPaymentAsks").size());
        assertThat(summary.get("claimAsks").asLong()).isEqualTo(bills.get("claimAsks").size());
        assertThat(summary.get("heldAsks").asLong()).isEqualTo(bills.get("heldAsks").size());
        assertThat(summary.get("sameOne").asLong())
                .isEqualTo(sameOne.get("totalElements").asLong());
        assertThat(summary.get("pairQuestions").asLong()).isEqualTo(pairs.get("questions").size());
        assertThat(summary.get("paidFromOutside").asLong()).isEqualTo(asks);
        assertThat(summary.get("billSuggestions").asLong())
                .isEqualTo(suggestions.get("totalElements").asLong());
        assertThat(summary.get("uncategorised").asLong())
                .isEqualTo(uncategorised.get("totalElements").asLong());

        long questions =
                summary.get("billAsks").asLong()
                        + summary.get("cardExtraAsks").asLong()
                        + summary.get("cardPaymentAsks").asLong()
                        + summary.get("claimAsks").asLong()
                        + summary.get("heldAsks").asLong()
                        + summary.get("sameOne").asLong()
                        + summary.get("pairQuestions").asLong()
                        + summary.get("paidFromOutside").asLong()
                        + summary.get("billSuggestions").asLong();
        long sortThem = summary.get("uncategorised").asLong() > 0 ? 1 : 0;
        assertThat(summary.get("total").asLong())
                .as("one per question, and one card for every row that needs a category")
                .isEqualTo(questions + sortThem);
        return summary;
    }

    private static JsonNode read(ApiClient client, String path) {
        ApiResponse response = client.get(path);
        assertThat(response.status()).as(path + " " + response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }
}
