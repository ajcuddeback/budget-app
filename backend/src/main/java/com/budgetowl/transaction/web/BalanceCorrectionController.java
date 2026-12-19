package com.budgetowl.transaction.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.idempotency.web.Idempotent;
import com.budgetowl.transaction.service.BalanceCorrection;
import com.budgetowl.transaction.service.BalanceCorrectionService;
import com.budgetowl.transaction.service.NewBalanceCorrection;
import com.budgetowl.transaction.web.BalanceCorrectionRequests.BalanceCorrectionRequest;
import com.budgetowl.transaction.web.BalanceCorrectionResponses.BalanceCorrectionResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Correct balance (docs/features/accounts.md). Thin, as every controller here: the household, the
 * role and the account are the service's to resolve.
 *
 * <p>The preview is a {@code POST} so a balance never sits in a URL or an access log.
 */
@RestController
@RequestMapping("/api/accounts/{id}/balance-corrections")
public class BalanceCorrectionController {

    private final BalanceCorrectionService corrections;

    public BalanceCorrectionController(BalanceCorrectionService corrections) {
        this.corrections = corrections;
    }

    /** Any member, a {@code VIEWER} included. Writes nothing. */
    @PostMapping("/preview")
    BalanceCorrectionResponse preview(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody BalanceCorrectionRequest body) {
        return BalanceCorrectionResponse.of(
                corrections.preview(caller.userId(), requested(id, body)));
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping
    @Idempotent
    ResponseEntity<BalanceCorrectionResponse> record(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody BalanceCorrectionRequest body) {
        BalanceCorrection recorded = corrections.record(caller.userId(), requested(id, body));
        return ResponseEntity.created(
                        URI.create("/api/transactions/" + recorded.transaction().id()))
                .body(BalanceCorrectionResponse.of(recorded));
    }

    private static NewBalanceCorrection requested(UUID accountId, BalanceCorrectionRequest body) {
        return new NewBalanceCorrection(accountId, body.statedBalance(), body.asOf(), body.note());
    }
}
