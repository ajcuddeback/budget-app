package com.budgetowl.api;

import java.util.List;
import java.util.UUID;

/**
 * Every route of {@code /api/bank-pairs} (ADR-0082), in one list that the authorization sweeps
 * ({@code AuthorizationEndpoints}), {@code BankPairIT} and {@code BankAccessIT} all read, so a
 * route added there joins each.
 */
public final class BankPairRoutes {

    private BankPairRoutes() {}

    /** One route, with a body that passes validation. */
    public record Route(String method, String path, String body, boolean write) {

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    /**
     * @param pair the matched pair's id in the paths
     * @param row a row's id in the paths
     */
    public static List<Route> everyRoute(UUID pair, UUID row) {
        String rows = "/api/bank-pairs/rows/" + row + "/answer";
        return List.of(
                new Route("GET", "/api/bank-pairs", null, false),
                new Route("GET", "/api/bank-pairs/rows/" + row + "/suggestions", null, false),
                new Route("POST", "/api/bank-pairs/" + pair + "/undo", "{}", true),
                new Route("POST", "/api/bank-pairs/dismiss", "{\"ids\":[\"" + pair + "\"]}", true),
                new Route("POST", rows, "{\"answer\":\"NONE\",\"withTransactionId\":null}", true),
                new Route("DELETE", rows, null, true));
    }
}
