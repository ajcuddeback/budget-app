package com.budgetowl.bill.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bill.service.BillChanges;
import com.budgetowl.bill.service.BillSaveUpService;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.NewBill;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.bill.service.StatusRecord;
import com.budgetowl.bill.web.BillRequests.CreateBillRequest;
import com.budgetowl.bill.web.BillRequests.DebtFromBillRequest;
import com.budgetowl.bill.web.BillRequests.MoveFromSavingsRequest;
import com.budgetowl.bill.web.BillRequests.PaysOffDebtRequest;
import com.budgetowl.bill.web.BillRequests.RecordStatusRequest;
import com.budgetowl.bill.web.BillRequests.SaveUpRequestBody;
import com.budgetowl.bill.web.BillRequests.SetAsideRequest;
import com.budgetowl.bill.web.BillRequests.UpdateBillRequest;
import com.budgetowl.bill.web.BillResponses.BillResponse;
import com.budgetowl.bill.web.BillResponses.BillsResponse;
import com.budgetowl.bill.web.BillResponses.MappingResponse;
import com.budgetowl.bill.web.BillResponses.OccurrenceResponse;
import com.budgetowl.bill.web.BillResponses.SetAsideResponse;
import com.budgetowl.checkin.service.ChargeRuleService;
import com.budgetowl.checkin.service.CheckInViews.ChargeRuleView;
import com.budgetowl.common.Change;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.debt.service.BillDebts;
import com.budgetowl.debt.service.BillDebts.DebtForBill;
import com.budgetowl.idempotency.web.Idempotent;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.planlink.service.PlanLinkViews.MarkedPaid;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The household's bills, and what it has recorded about them.
 *
 * <p>No household in any path (ADR-0026); it is resolved from the caller's verified membership
 * inside {@link BillService}. An id in a path is a lookup key — another household's is a {@code
 * 404}, never a {@code 403}.
 *
 * <p>An occurrence is addressed by its <b>due date</b>, not by an id: for most of its life it has
 * no row (ADR-0032). {@code PUT} rather than {@code POST}, because the URL is valid before anything
 * exists at it and recording the same status twice is the same request twice.
 *
 * <p>Both the month and the due date are bound by Spring as a {@code YearMonth} and a {@code
 * LocalDate}. A malformed one is a {@code 400} before any of this runs, and neither ever reaches a
 * query as text.
 */
@RestController
@RequestMapping("/api/bills")
public class BillController {

    private final BillService bills;
    private final ChargeRuleService chargeRules;
    private final BillDebts billDebts;
    private final PlanLinkService planLinks;
    private final BillSaveUpService saveUps;

    public BillController(
            BillService bills,
            ChargeRuleService chargeRules,
            BillDebts billDebts,
            PlanLinkService planLinks,
            BillSaveUpService saveUps) {
        this.saveUps = saveUps;
        this.bills = bills;
        this.chargeRules = chargeRules;
        this.billDebts = billDebts;
        this.planLinks = planLinks;
    }

    /**
     * One month's bills, each with the occurrences its schedule implies.
     *
     * @param period the month, as {@code 2026-08}. Required: defaulting to "now" on the server
     *     would make the answer depend on the server's clock rather than on the person's
     */
    @GetMapping
    BillsResponse list(
            TransportAuthentication caller,
            @RequestParam YearMonth period,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        BillsForPeriod found = bills.list(caller.userId(), period, includeInactive);
        // Each bill's charge rules (slice 14), in one more query for the whole list. Both services
        // resolve the household from the caller; neither trusts the other's ids.
        Set<UUID> ids = new HashSet<>();
        for (BillView bill : found.bills()) {
            ids.add(bill.id());
        }
        Map<UUID, List<MappingResponse>> mappings = new HashMap<>();
        for (Map.Entry<UUID, List<ChargeRuleView>> rules :
                chargeRules.forBills(caller.userId(), ids).entrySet()) {
            mappings.put(
                    rules.getKey(),
                    rules.getValue().stream()
                            .map(
                                    rule ->
                                            new MappingResponse(
                                                    rule.id(),
                                                    rule.payeeName(),
                                                    rule.accountId(),
                                                    rule.accountName(),
                                                    rule.accountLastFour()))
                            .toList());
        }
        return BillsResponse.of(found, mappings, saveUps.offered());
    }

    /**
     * {@code OWNER} or {@code MEMBER}, enforced in the service. With {@code paysOffDebt}, the debt
     * is created or linked in the same transaction.
     */
    @PostMapping
    ResponseEntity<BillResponse> create(
            TransportAuthentication caller, @Valid @RequestBody CreateBillRequest body) {
        BillView created =
                billDebts.create(
                        caller.userId(),
                        new NewBill(
                                body.name(),
                                body.expectedAmount(),
                                body.schedule().toRecurrence(),
                                body.categoryId(),
                                body.varies(),
                                body.tolerance(),
                                body.startDate(),
                                body.paidFromAccountId(),
                                body.payUrl(),
                                body.endDate(),
                                saveUpOf(body.saveUp())),
                        debtFor(body.paysOffDebt()));
        return ResponseEntity.created(URI.create("/api/bills/" + created.id()))
                .body(BillResponse.of(created));
    }

    @GetMapping("/{id}")
    BillResponse one(
            TransportAuthentication caller, @PathVariable UUID id, @RequestParam YearMonth period) {
        return BillResponse.of(bills.get(caller.userId(), id, period));
    }

    @PatchMapping("/{id}")
    BillResponse update(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateBillRequest body) {
        return BillResponse.of(
                billDebts.update(
                        caller.userId(),
                        id,
                        new BillChanges(
                                body.name(),
                                body.expectedAmount(),
                                body.schedule() == null ? null : body.schedule().toRecurrence(),
                                body.categoryIdChange(),
                                body.amountVaries(),
                                body.tolerance(),
                                body.active(),
                                body.startDateChange(),
                                body.paidFromAccountIdChange(),
                                body.payUrlChange(),
                                body.effectiveFrom(),
                                body.version(),
                                body.endDateChange(),
                                switch (body.saveUpChange()) {
                                    case Change.Unchanged<SaveUpRequestBody> ignored ->
                                            Change.unchanged();
                                    case Change.Cleared<SaveUpRequestBody> ignored ->
                                            Change.cleared();
                                    case Change.SetTo<SaveUpRequestBody> on ->
                                            Change.setTo(saveUpOf(on.value()));
                                }),
                        debtFor(body.paysOffDebt())));
    }

    private static BillSaveUpService.SaveUpRequest saveUpOf(SaveUpRequestBody body) {
        return body == null
                ? null
                : new BillSaveUpService.SaveUpRequest(body.accountId(), body.alreadySaved());
    }

    /**
     * Sets money aside for a bill saving up (#212): records a transfer into its savings account, an
     * earmark from savings itself, or links the bank's money-in row there. {@code OWNER} or {@code
     * MEMBER}.
     */
    @PostMapping("/{id}/set-asides")
    @Idempotent
    ResponseEntity<SetAsideResponse> setAside(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody SetAsideRequest body) {
        SetAsideResponse created =
                SetAsideResponse.of(
                        saveUps.setAside(
                                caller.userId(),
                                id,
                                body.date(),
                                body.amount(),
                                body.fromAccountId(),
                                body.transactionId(),
                                body.today()));
        return ResponseEntity.created(
                        URI.create("/api/bills/" + id + "/set-asides/" + created.id()))
                .body(created);
    }

    /** The bill's set-asides, newest first. Any member. */
    @GetMapping("/{id}/set-asides")
    com.budgetowl.common.web.PageResponse<SetAsideResponse> setAsides(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        int clamped = Math.min(Math.max(size, 1), 200);
        org.springframework.data.domain.Page<SetAsideResponse> found =
                saveUps.setAsides(caller.userId(), id, page, clamped).map(SetAsideResponse::of);
        return new com.budgetowl.common.web.PageResponse<>(
                found.getContent(),
                Math.max(page, 0),
                clamped,
                found.getTotalElements(),
                found.getTotalPages());
    }

    /** Removes a set-aside and what it recorded. Another bill's is a {@code 404}. */
    @DeleteMapping("/{id}/set-asides/{setAsideId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeSetAside(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID setAsideId) {
        saveUps.removeSetAside(caller.userId(), id, setAsideId);
    }

    /**
     * "Move $600 from Savings", later (#212): {@code {}} records the move, {@code {transactionId}}
     * links the bank's transfer instead.
     */
    @PostMapping("/{id}/occurrences/{dueDate}/move-from-savings")
    @Idempotent
    OccurrenceResponse moveFromSavings(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable LocalDate dueDate,
            @Valid @RequestBody MoveFromSavingsRequest body) {
        saveUps.moveLater(caller.userId(), id, dueDate, body.transactionId());
        return OccurrenceResponse.of(bills.recordedOccurrence(caller.userId(), id, dueDate));
    }

    private static DebtForBill debtFor(PaysOffDebtRequest request) {
        if (request == null) {
            return null;
        }
        DebtFromBillRequest create = request.create();
        return create == null
                ? new DebtForBill(request.debtId(), null, null, null, null, null, null)
                : new DebtForBill(
                        request.debtId(),
                        create.name(),
                        create.type(),
                        create.servicer(),
                        create.balance(),
                        create.balanceDate(),
                        create.apr());
    }

    /**
     * Deletes the bill and everything recorded about it. No transaction is deleted.
     *
     * <p>Retiring it — {@code PATCH} with {@code active: false} — is the usual answer and keeps the
     * record of the periods it was paid in.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        bills.delete(caller.userId(), id);
    }

    // ----------------------------------------------------------------------------- occurrences

    /**
     * Records a status against one occurrence — the one-tap action on the page.
     *
     * <p>Idempotent, and it creates the row if there is not one. A date the bill's schedule does
     * not imply is a {@code 404}: the URL names an occurrence that does not and cannot exist. An
     * {@code IRREGULAR} bill is the exception — it projects nothing, so recording against a date is
     * what brings the occurrence into being.
     */
    @PutMapping("/{id}/occurrences/{dueDate}")
    @Idempotent
    OccurrenceResponse record(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable LocalDate dueDate,
            @Valid @RequestBody RecordStatusRequest body) {
        DeclinedBankRows.declare(body.bankRowsDeclined());
        if (body.bankMatchToken() != null) {
            return OccurrenceResponse.of(
                    planLinks.markBillPaidFromBankRow(
                            caller.userId(),
                            id,
                            dueDate,
                            body.bankMatchToken(),
                            body.paidFromAccountId(),
                            body.actualAmount(),
                            body.paidDate(),
                            body.today(),
                            body.recordsDebtPayment(),
                            body.recordsSecondDebtPayment()));
        }
        if (body.transactionId() != null) {
            // Linking an existing transaction is the plan-link attach, rule for rule.
            return OccurrenceResponse.of(
                    planLinks.markBillPaidWithTransaction(
                            caller.userId(),
                            id,
                            dueDate,
                            body.transactionId(),
                            // Absent is never, on purpose (0.8.2 review, M2): the Bills sheet of a
                            // phone a release behind sends nothing when its box is unticked.
                            body.recordsDebtPayment(),
                            body.recordsSecondDebtPayment()));
        }
        // Through the plan-link service so the debt's side (#127) is taken in the lock order.
        OccurrenceView recorded =
                planLinks.recordOccurrence(
                        caller.userId(),
                        id,
                        dueDate,
                        new StatusRecord(
                                body.status(),
                                body.actualAmount(),
                                body.paidDate(),
                                body.today(),
                                body.paidFromAccountId(),
                                body.requiresTransaction(),
                                body.movesFromSavings()),
                        body.recordsDebtPayment());
        return OccurrenceResponse.of(
                new MarkedPaid(
                        recorded,
                        planLinks.debtPaymentAnswers(caller.userId(), id, dueDate),
                        null));
    }

    /**
     * Forgets what was recorded, so the date reads as its projection again.
     *
     * <p>Not the same as recording {@code DUE}: that is an assertion and this is the absence of
     * one. A household that ticked the wrong bill off wants the record gone.
     */
    @DeleteMapping("/{id}/occurrences/{dueDate}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forget(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable LocalDate dueDate) {
        planLinks.forgetOccurrence(caller.userId(), id, dueDate);
    }
}
