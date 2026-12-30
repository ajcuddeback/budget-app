package com.budgetowl.debt.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.card.service.CardHeldDebtPayments;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.debt.service.BalanceConfirmation;
import com.budgetowl.debt.service.DebtChanges;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.NewDebt;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.debt.service.PaymentChanges;
import com.budgetowl.debt.web.DebtRequests.ConfirmBalanceRequest;
import com.budgetowl.debt.web.DebtRequests.CorrectPaymentRequest;
import com.budgetowl.debt.web.DebtRequests.CreateDebtRequest;
import com.budgetowl.debt.web.DebtRequests.FollowCardRequest;
import com.budgetowl.debt.web.DebtRequests.LogPaymentRequest;
import com.budgetowl.debt.web.DebtRequests.PreviewPaymentRequest;
import com.budgetowl.debt.web.DebtRequests.UpdateDebtRequest;
import com.budgetowl.debt.web.DebtResponses.DebtDetailResponse;
import com.budgetowl.debt.web.DebtResponses.DebtsResponse;
import com.budgetowl.debt.web.DebtResponses.PaymentPageResponse;
import com.budgetowl.debt.web.DebtResponses.PaymentPreviewResponse;
import com.budgetowl.debt.web.DebtResponses.PaymentResponse;
import com.budgetowl.debt.web.DebtResponses.ScheduleResponse;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The household's debts, their terms and their payments.
 *
 * <p>No household in any path (ADR-0026); it is resolved from the caller's verified membership
 * inside the services. An id in a path is a lookup key — another household's debt is a {@code 404},
 * never a {@code 403}, so there is no oracle to build.
 *
 * <p>The route takes the debt's <b>id</b> rather than a slug, although the canvas shows one ({@code
 * /debt-plan/visa-8823}): a slug would need a second unique key per household and would leak the
 * debt's name into browser history and server logs.
 *
 * <p>Archive and un-archive are sub-resources rather than a field on {@code PATCH}, as accounts do
 * it: retiring something is a different act from editing it. Confirming a balance is one too,
 * because it can write a correction row and reopen a settled debt.
 *
 * <p>Both credential transports reach every route with identical authorization (ADR-0018). Roles
 * are enforced in the service layer, never here.
 */
@RestController
@RequestMapping("/api/debts")
// Deliberately NOT @Validated — see DebtPlanController and ArchitectureTest, which refuses it.
// Spring MVC validates constrained handler parameters and @Valid bodies natively and answers 400;
// @Validated would swap that for an unhandled ConstraintViolationException and a 500.
public class DebtController {

    private final DebtService debts;
    private final DebtPaymentService payments;
    private final CardHeldDebtPayments heldAtACard;

    public DebtController(
            DebtService debts, DebtPaymentService payments, CardHeldDebtPayments heldAtACard) {
        this.heldAtACard = heldAtACard;
        this.debts = debts;
        this.payments = payments;
    }

    /**
     * Every debt, with its derived balance, its rung, what it is paying and when it clears.
     *
     * @param includeArchived default false: an archived debt disappears from the list and from the
     *     ladder, and each row carries {@code archived} so a client that asks for them can tell
     */
    @GetMapping
    DebtsResponse list(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "false") boolean includeArchived) {
        return DebtsResponse.of(debts.list(caller.userId(), includeArchived));
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping
    @Idempotent
    ResponseEntity<DebtDetailResponse> create(
            TransportAuthentication caller, @Valid @RequestBody CreateDebtRequest body) {
        DebtDetailResponse created =
                DebtDetailResponse.of(
                        debts.create(
                                caller.userId(),
                                new NewDebt(
                                        body.name(),
                                        body.kind(),
                                        body.type(),
                                        body.servicer(),
                                        body.currency(),
                                        body.balance(),
                                        body.balanceDate(),
                                        body.apr(),
                                        body.minimumPayment(),
                                        body.originalBalance(),
                                        body.payment(),
                                        body.monthsLeft(),
                                        body.payoffMonth(),
                                        body.accountId(),
                                        body.billId(),
                                        body.payUrl(),
                                        body.optional(),
                                        body.creditLimit())));
        return ResponseEntity.created(URI.create("/api/debts/" + created.debt().id()))
                .body(created);
    }

    /** The terms, each field flagged, with the progress, the projection and the chart series. */
    @GetMapping("/{id}")
    DebtDetailResponse one(TransportAuthentication caller, @PathVariable UUID id) {
        return DebtDetailResponse.of(debts.get(caller.userId(), id));
    }

    /**
     * The terms editor.
     *
     * <p>Carries the entered set <b>explicitly</b>: per solver field, a value to enter or an
     * explicit null to release it to the solver. An absent field is left exactly as it was.
     */
    @PatchMapping("/{id}")
    DebtDetailResponse update(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateDebtRequest body) {
        return DebtDetailResponse.of(
                debts.update(
                        caller.userId(),
                        id,
                        new DebtChanges(
                                body.name(),
                                body.kind(),
                                body.type(),
                                body.servicerChange(),
                                body.minimumPayment(),
                                body.originalBalanceChange(),
                                body.aprChange(),
                                body.paymentChange(),
                                body.monthsLeftChange(),
                                body.payoffMonthChange(),
                                body.accountIdChange(),
                                body.billIdChange(),
                                body.customOrderChange(),
                                body.payUrlChange(),
                                body.optional(),
                                body.effectiveMonth(),
                                body.version(),
                                body.creditLimitChange())));
    }

    /** Takes the debt and its own payment history. No transactions, ever (ADR-0035). */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        debts.delete(caller.userId(), id);
    }

    @PostMapping("/{id}/archive")
    DebtDetailResponse archive(TransportAuthentication caller, @PathVariable UUID id) {
        return DebtDetailResponse.of(debts.archive(caller.userId(), id));
    }

    @PostMapping("/{id}/unarchive")
    DebtDetailResponse unarchive(TransportAuthentication caller, @PathVariable UUID id) {
        return DebtDetailResponse.of(debts.unarchive(caller.userId(), id));
    }

    /**
     * <b>Follow the linked card</b> (ADR-0092): archives this hand-kept card debt and answers with
     * the card-backed debt that takes its place, {@code 201} at that debt's address. {@code OWNER}
     * or {@code MEMBER}, enforced in the service.
     */
    @PostMapping("/{id}/follow-card")
    @Idempotent
    ResponseEntity<DebtDetailResponse> followCard(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody FollowCardRequest body) {
        DebtDetailResponse created =
                DebtDetailResponse.of(
                        debts.followCard(caller.userId(), id, body.accountId(), body.version()));
        return ResponseEntity.created(URI.create("/api/debts/" + created.debt().id()))
                .body(created);
    }

    /**
     * Confirms or corrects the balance from a statement.
     *
     * <p>Writes the anchor, and a {@code STATEMENT_CORRECTION} row where the figure disagrees with
     * the arithmetic. The one write a settled debt accepts, because a correction is how a household
     * says the balance came back.
     */
    @PostMapping("/{id}/balance")
    DebtDetailResponse confirmBalance(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody ConfirmBalanceRequest body) {
        return DebtDetailResponse.of(
                debts.confirmBalance(
                        caller.userId(),
                        id,
                        new BalanceConfirmation(body.balance(), body.balanceDate(), body.note())));
    }

    /**
     * The payment history, <b>paginated</b> (docs/guides/api-style.md).
     *
     * <p>A household with years of records has more payments than one response should carry, which
     * the feature doc's threat model names as a finding. Default size 50, maximum 200, and a
     * request over the maximum is clamped rather than rejected.
     */
    /**
     * The amortization schedule, by year. Read-only and household-scoped; a {@code VIEWER} may read
     * it. At most 600 rows, the projection's own cap.
     */
    @GetMapping("/{id}/schedule")
    ScheduleResponse schedule(TransportAuthentication caller, @PathVariable UUID id) {
        return ScheduleResponse.of(debts.schedule(caller.userId(), id));
    }

    @GetMapping("/{id}/payments")
    PaymentPageResponse payments(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return PaymentPageResponse.of(payments.list(caller.userId(), id, page, size));
    }

    /**
     * What logging a payment would record, without recording it.
     *
     * <p>Writes nothing. The log-a-payment sheet calls it so the household sees the split and the
     * resulting balance <b>before</b> committing — the server's own figures, so the browser holds
     * no second copy of the interest formula to drift from this one.
     *
     * <p><b>A {@code POST} with a body, although it writes nothing.</b> It began as a {@code GET}
     * with {@code ?amount=}, and a URL is the one part of a request every layer logs: a reverse
     * proxy's access log by default, and Spring's own {@code DispatcherServlet} line at {@code
     * DEBUG}, which masks the decoded parameters and prints the raw query string anyway. It is also
     * why it needs write access rather than membership: this repository's convention is that a
     * non-{@code GET} is a write a {@code VIEWER} is refused, and the preview exists only to serve
     * the log-a-payment sheet, which a {@code VIEWER} never sees. Least privilege costs nobody
     * anything here.
     */
    @PostMapping("/{id}/payments/preview")
    PaymentPreviewResponse previewPayment(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody PreviewPaymentRequest body) {
        return PaymentPreviewResponse.of(
                payments.preview(caller.userId(), id, body.amount(), body.paidDate()),
                payments.billDatesDue(caller.userId(), id, body.paidDate()),
                payments.paidByItsBill(caller.userId(), id, body.paidDate()).orElse(null),
                payments.possibleDueDate(caller.userId(), id, body.paidDate()).orElse(null),
                payments.billDatesNear(caller.userId(), id, body.paidDate()));
    }

    /**
     * Logs a payment.
     *
     * <p>Writes no transaction and moves no account balance, <b>unless {@code recordTransaction} is
     * true</b> with a {@code paidFromAccountId}, which records the spending in the same save (#88,
     * ADR-0045). An optional {@code transactionId} names the real movement the household already
     * recorded.
     */
    @PostMapping("/{id}/payments")
    @Idempotent
    ResponseEntity<PaymentResponse> logPayment(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody LogPaymentRequest body) {
        DeclinedBankRows.declare(body.bankRowsDeclined());
        PaymentResponse logged =
                PaymentResponse.of(
                        heldAtACard.log(
                                caller.userId(),
                                id,
                                new NewDebtPayment(
                                        body.paidDate(),
                                        body.amount(),
                                        body.transactionId(),
                                        body.billOccurrenceId(),
                                        body.paidFromAccountId(),
                                        body.note(),
                                        body.plannedExtraId(),
                                        body.plannedExtraPart(),
                                        body.recordTransaction(),
                                        body.bankMatchToken(),
                                        body.billDueDate(),
                                        body.confirmSecondPayment(),
                                        body.extraPayment())));
        return ResponseEntity.created(URI.create("/api/debts/" + id + "/payments/" + logged.id()))
                .body(logged);
    }

    /**
     * Takes back "Yes, that was it" (#176): the payment no longer says which bill date it pays, and
     * the date is derived again. Nothing moves, unless the bank's row on that date was held back
     * for this payment and nothing else may be it: then the bank's payment is recorded on the debt,
     * as its automatic mark would have. {@code 409 conflict} when it says none.
     */
    @DeleteMapping("/{id}/payments/{paymentId}/claim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unclaim(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID paymentId) {
        payments.unclaimBillDate(caller.userId(), id, paymentId);
    }

    /**
     * Corrects a payment. The interest that was true on the day is kept — see {@code
     * PaymentChanges}.
     */
    @PatchMapping("/{id}/payments/{paymentId}")
    PaymentResponse correctPayment(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID paymentId,
            @Valid @RequestBody CorrectPaymentRequest body) {
        return PaymentResponse.of(
                payments.correct(
                        caller.userId(),
                        id,
                        paymentId,
                        new PaymentChanges(
                                body.paidDate(),
                                body.amount(),
                                body.transactionIdChange(),
                                body.paidFromAccountIdChange(),
                                body.noteChange(),
                                body.plannedExtraIdChange(),
                                body.plannedExtraPartChange(),
                                body.version(),
                                Boolean.TRUE.equals(body.confirmSecondPayment()))));
    }

    /**
     * Removes a payment. The balance moves back; a transaction the payment recorded goes with it,
     * and one it was merely linked to is left alone. A payment logged by hand that the bank's row
     * on its bill date was held back for leaves that row recorded on the debt when nothing else may
     * be it, or asked about in Needs you (#176).
     */
    @DeleteMapping("/{id}/payments/{paymentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePayment(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID paymentId) {
        payments.delete(caller.userId(), id, paymentId);
    }
}
