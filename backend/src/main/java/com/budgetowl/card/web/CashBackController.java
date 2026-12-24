package com.budgetowl.card.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.card.service.CardCashBackService;
import com.budgetowl.card.service.CashBackView;
import com.budgetowl.card.service.NewCashBack;
import com.budgetowl.card.web.CashBackDtos.CashBackRateRequest;
import com.budgetowl.card.web.CashBackDtos.CashBackReportResponse;
import com.budgetowl.card.web.CashBackDtos.CashBackResponse;
import com.budgetowl.card.web.CashBackDtos.CashBackSummaryResponse;
import com.budgetowl.card.web.CashBackDtos.RecordCashBackRequest;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * A card's cash back (docs/features/money-flow.md, "Cash back", #148), and the household's total
 * for Insights.
 *
 * <p>Thin, as every controller here: the household, the role and every id are the service's to
 * resolve, and nothing in a body names a household or a user. Reads are any member's; writes are
 * {@code OWNER} or {@code MEMBER}, enforced in the service.
 */
@RestController
public class CashBackController {

    private final CardCashBackService cashBack;

    public CashBackController(CardCashBackService cashBack) {
        this.cashBack = cashBack;
    }

    @GetMapping("/api/accounts/{id}/cash-back")
    CashBackSummaryResponse summary(TransportAuthentication caller, @PathVariable UUID id) {
        return CashBackSummaryResponse.of(cashBack.summary(caller.userId(), id));
    }

    @PostMapping("/api/accounts/{id}/cash-back")
    @Idempotent
    ResponseEntity<CashBackResponse> record(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody RecordCashBackRequest body) {
        DeclinedBankRows.declare(body.bankRowsDeclined());
        CashBackView recorded =
                cashBack.record(
                        caller.userId(),
                        id,
                        new NewCashBack(
                                body.amount(),
                                body.date(),
                                body.depositAccountId(),
                                body.note(),
                                body.bankMatchToken()));
        return ResponseEntity.created(
                        URI.create("/api/accounts/" + id + "/cash-back/" + recorded.id()))
                .body(CashBackResponse.of(recorded));
    }

    /** Undo: a row it recorded goes with it; a row from the bank stays (ADR-0045, rule 30). */
    @DeleteMapping("/api/accounts/{id}/cash-back/{cashBackId}")
    ResponseEntity<Void> remove(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID cashBackId) {
        cashBack.remove(caller.userId(), id, cashBackId);
        return ResponseEntity.noContent().build();
    }

    /** Moves no money. */
    @PutMapping("/api/accounts/{id}/cash-back-rate")
    CashBackSummaryResponse rate(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody CashBackRateRequest body) {
        return CashBackSummaryResponse.of(cashBack.rate(caller.userId(), id, body.rate()));
    }

    @GetMapping("/api/reports/cash-back")
    CashBackReportResponse report(TransportAuthentication caller) {
        return CashBackReportResponse.of(cashBack.report(caller.userId()));
    }
}
