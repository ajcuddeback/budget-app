package com.budgetowl.debt.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.debt.service.DebtPastBalanceService;
import com.budgetowl.debt.web.DebtRequests.PastBalanceRequest;
import com.budgetowl.debt.web.DebtResponses.KeptBalancePageResponse;
import com.budgetowl.debt.web.DebtResponses.KeptBalanceResponse;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A debt's kept balances and the old statements a household adds to them (docs/features/debt-
 * plan.md, "Actual progress and the Today line", #73).
 *
 * <p>No household in any path (ADR-0026): it is resolved from the caller's verified membership in
 * the service, and a debt or balance that is not the household's is a {@code 404}. A {@code VIEWER}
 * may list and may neither add nor remove; the service enforces it, never this class. <b>None of
 * these routes changes the debt's current balance, {@code /api/debts} or the plan.</b>
 *
 * <p>Not {@code @Validated}, for the reason {@link DebtController} gives.
 */
@RestController
@RequestMapping("/api/debts/{id}")
public class DebtPastBalanceController {

    private final DebtPastBalanceService pastBalances;

    public DebtPastBalanceController(DebtPastBalanceService pastBalances) {
        this.pastBalances = pastBalances;
    }

    /** The balances kept for the debt, newest date first, paginated. */
    @GetMapping("/balances")
    KeptBalancePageResponse balances(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return KeptBalancePageResponse.of(pastBalances.list(caller.userId(), id, page, size));
    }

    /** Adds an old statement: what the debt owed on an earlier date. */
    @PostMapping("/past-balances")
    @Idempotent
    ResponseEntity<KeptBalanceResponse> add(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody PastBalanceRequest body) {
        KeptBalanceResponse created =
                KeptBalanceResponse.of(
                        pastBalances.add(caller.userId(), id, body.balance(), body.date()));
        return ResponseEntity.created(URI.create("/api/debts/" + id + "/balances")).body(created);
    }

    /** Removes an old statement; a confirmed balance is refused. */
    @DeleteMapping("/past-balances/{anchorId}")
    ResponseEntity<Void> remove(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID anchorId) {
        pastBalances.remove(caller.userId(), id, anchorId);
        return ResponseEntity.noContent().build();
    }
}
