package com.budgetowl.billmatch.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bankpair.service.CardPaymentQuestions;
import com.budgetowl.billmatch.domain.AskReason;
import com.budgetowl.billmatch.service.BillMatchDecider;
import com.budgetowl.billmatch.service.BillMatchInbox;
import com.budgetowl.billmatch.service.StatementNameService;
import com.budgetowl.billmatch.service.StatementNameService.NameInput;
import com.budgetowl.billmatch.service.StatementNameService.NameView;
import com.budgetowl.card.service.CardPaymentExtras;
import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.planlink.service.PossibleClaimQuestions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A bill's statement names, and what they marked or ask (ADR-0083,
 * docs/features/bills-and-income.md, "How it shows on your statement"). Any member reads; writes
 * need {@code OWNER} or {@code MEMBER}, checked in the services before any lookup. Amounts are
 * strings on the wire (ADR-0006).
 */
@RestController
public class BillMatchController {

    private final StatementNameService names;
    private final BillMatchInbox inbox;
    private final CardPaymentExtras cardExtras;
    private final CardPaymentQuestions cardQuestions;
    private final PossibleClaimQuestions claimQuestions;

    public BillMatchController(
            StatementNameService names,
            BillMatchInbox inbox,
            CardPaymentExtras cardExtras,
            CardPaymentQuestions cardQuestions,
            PossibleClaimQuestions claimQuestions) {
        this.cardQuestions = cardQuestions;
        this.claimQuestions = claimQuestions;
        this.names = names;
        this.inbox = inbox;
        this.cardExtras = cardExtras;
    }

    /**
     * One statement name. The text limit is in code points in the service, after trimming; the
     * {@code @Size} here only stops an absurd body early. No kind means contains.
     */
    public record NameRequest(
            @NotNull @Size(min = 1, max = 400) String matchText,
            RuleMatchKind matchKind,
            UUID accountId) {

        NameInput input() {
            return new NameInput(matchKind, matchText, accountId);
        }

        @Override
        public String toString() {
            return "NameRequest[" + matchKind + "]";
        }
    }

    /** Every name the bill should have. */
    public record ReplaceRequest(
            @NotNull @Size(max = 10) List<@NotNull @Valid NameRequest> names) {}

    /** One more, from a row: {@code transactionId} is then decided at once. */
    public record AddRequest(
            @NotNull @Size(min = 1, max = 400) String matchText,
            RuleMatchKind matchKind,
            UUID accountId,
            UUID transactionId) {

        @Override
        public String toString() {
            return "AddRequest[" + matchKind + "]";
        }
    }

    /** Mark paid, from a question: one of its choices. */
    /**
     * One of the item's choices. {@code countExtra} answers "Count the extra $X toward {Month}'s
     * planned extra?" (#170): optional, and without it the answer is the plain Mark paid.
     */
    public record MarkPaidRequest(
            @NotNull UUID billId, @NotNull LocalDate dueDate, Boolean countExtra) {}

    /** The marks Home's line listed. */
    public record ReviewedRequest(@NotNull @Size(max = 100) List<@NotNull UUID> ids) {}

    public record NameResponse(
            UUID id,
            RuleMatchKind matchKind,
            String matchText,
            UUID accountId,
            String accountName) {

        static NameResponse of(NameView view) {
            return new NameResponse(
                    view.id(),
                    view.matchKind(),
                    view.matchText(),
                    view.accountId(),
                    view.accountName());
        }

        @Override
        public String toString() {
            return "NameResponse[" + id + "]";
        }
    }

    public record NamesResponse(List<NameResponse> names) {}

    /** {@code decided}: {@code NONE}, {@code MARKED} or {@code ASKED}, for the row sent. */
    public record AddResponse(NameResponse name, BillMatchDecider.Result decided) {}

    public record PreviewRow(
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String payeeName,
            String accountName) {

        @Override
        public String toString() {
            return "PreviewRow[" + transactionId + "]";
        }
    }

    public record PreviewResponse(List<PreviewRow> rows, int matched) {}

    public record ChoiceResponse(
            UUID billId,
            String billName,
            LocalDate dueDate,
            BigDecimal low,
            BigDecimal high,
            boolean amountVaries) {

        @Override
        public String toString() {
            return "ChoiceResponse[" + billId + "]";
        }
    }

    public record AskResponse(
            UUID id,
            AskReason reason,
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String payeeName,
            String accountName,
            List<ChoiceResponse> choices,
            CountExtraResponse countExtra) {

        @Override
        public String toString() {
            return "AskResponse[" + id + "]";
        }
    }

    /**
     * "Count the extra $X toward {Month}'s planned extra?" (#170): on an out-of-range question
     * about a debt's bill paid by more than it was due, in a month with a planned extra for that
     * debt that still has something left. Null on every other question, which a client that does
     * not know this field shows as before.
     *
     * @param month {@code YYYY-MM}
     * @param amount a plain money string: what of the payment would count toward it
     */
    public record CountExtraResponse(
            UUID plannedExtraId, String month, BigDecimal amount, UUID debtId, String debtName) {

        static CountExtraResponse of(BillMatchInbox.CountExtra offer) {
            return offer == null
                    ? null
                    : new CountExtraResponse(
                            offer.plannedExtraId(),
                            offer.month().toString(),
                            offer.amount(),
                            offer.debtId(),
                            offer.debtName());
        }

        @Override
        public String toString() {
            return "CountExtraResponse[" + plannedExtraId + "]";
        }
    }

    public record MarkResponse(
            UUID id,
            UUID transactionId,
            UUID billId,
            String billName,
            LocalDate dueDate,
            LocalDate date,
            BigDecimal amount,
            String accountName) {

        @Override
        public String toString() {
            return "MarkResponse[" + id + "]";
        }
    }

    /**
     * A card payment Needs you asks about (#172): "Count the extra $X toward {Month}'s planned
     * extra?". Answered at {@code POST /api/card-payments/{transferGroupId}/count-extra}.
     *
     * @param amount what arrived on the card, a plain money string
     */
    public record CardExtraResponse(
            UUID transferGroupId,
            UUID transactionId,
            UUID cardId,
            String cardName,
            String fromAccountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            CountExtraResponse countExtra) {

        static CardExtraResponse of(CardPaymentExtras.Ask ask) {
            CardPaymentExtras.CountExtra offer = ask.countExtra();
            return new CardExtraResponse(
                    ask.transferGroupId(),
                    ask.transactionId(),
                    ask.cardId(),
                    ask.cardName(),
                    ask.fromAccountName(),
                    ask.date(),
                    ask.amount(),
                    ask.currency(),
                    new CountExtraResponse(
                            offer.plannedExtraId(),
                            offer.month().toString(),
                            offer.amount(),
                            offer.debtId(),
                            offer.debtName()));
        }

        @Override
        public String toString() {
            return "CardExtraResponse[" + transferGroupId + "]";
        }
    }

    /**
     * Everything the bills matched and ask. {@code cardExtras} (#172) is the card payments asked
     * about, in the same Needs you; a client that does not know it shows what it did before.
     */
    public record InboxResponse(
            List<MarkResponse> marked,
            List<AskResponse> asks,
            int asksTotal,
            String currency,
            List<CardExtraResponse> cardExtras,
            List<CardPaymentAskResponse> cardPaymentAsks,
            List<ClaimAskResponse> claimAsks,
            List<HeldAskResponse> heldAsks) {}

    /**
     * "Your bank paid {billName} {rowAmount} on {rowDate}. Record it on {debtName}?" (the review of
     * 993b8a2f): the bank's row paid {@code dueDate} while a payment logged by hand held the debt's
     * pay-down back, and nothing claims the date now. Answered at {@code POST
     * /api/bill-matches/held/{occurrenceId}/record} (Yes; returns the payment, whose delete is the
     * undo) or {@code .../leave} (No; records nothing). Absent from a server a release behind.
     */
    public record HeldAskResponse(
            UUID occurrenceId,
            UUID billId,
            String billName,
            LocalDate dueDate,
            UUID debtId,
            String debtName,
            BigDecimal rowAmount,
            LocalDate rowDate,
            String currency) {

        static HeldAskResponse of(PossibleClaimQuestions.HeldAsk ask) {
            return new HeldAskResponse(
                    ask.occurrenceId(),
                    ask.billId(),
                    ask.billName(),
                    ask.dueDate(),
                    ask.debtId(),
                    ask.debtName(),
                    ask.rowAmount().amount(),
                    ask.rowDate(),
                    ask.rowAmount().currency().getCurrencyCode());
        }

        @Override
        public String toString() {
            return "HeldAskResponse[" + occurrenceId + "]";
        }
    }

    /**
     * Yes, record it: the payment logged, for its Undo ({@code DELETE
     * /api/debts/{id}/payments/{pid}}).
     */
    public record HeldRecordResponse(UUID paymentId) {}

    @PostMapping("/api/bill-matches/held/{occurrenceId}/record")
    @com.budgetowl.idempotency.web.Idempotent
    HeldRecordResponse heldRecord(TransportAuthentication caller, @PathVariable UUID occurrenceId) {
        return new HeldRecordResponse(claimQuestions.record(caller.userId(), occurrenceId));
    }

    @PostMapping("/api/bill-matches/held/{occurrenceId}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void heldLeave(TransportAuthentication caller, @PathVariable UUID occurrenceId) {
        claimQuestions.leave(caller.userId(), occurrenceId);
    }

    /**
     * "Was your {paymentAmount} payment on {paymentDate} the {dueDate} payment for {debtName}?"
     * (#176): the bank's row marked {@code dueDate} paid, and a payment logged by hand early may be
     * that one, so no debt payment was logged. Answered at {@code POST
     * /api/bill-matches/claims/{occurrenceId}/yes} {@code {paymentId}} or {@code .../no}. Absent
     * from a server a release behind.
     */
    public record ClaimAskResponse(
            UUID occurrenceId,
            UUID billId,
            String billName,
            LocalDate dueDate,
            UUID debtId,
            String debtName,
            UUID paymentId,
            BigDecimal paymentAmount,
            LocalDate paymentDate,
            BigDecimal rowAmount,
            LocalDate rowDate,
            String currency) {

        static ClaimAskResponse of(PossibleClaimQuestions.Question question) {
            return new ClaimAskResponse(
                    question.occurrenceId(),
                    question.billId(),
                    question.billName(),
                    question.dueDate(),
                    question.debtId(),
                    question.debtName(),
                    question.paymentId(),
                    question.paymentAmount().amount(),
                    question.paymentDate(),
                    question.rowAmount().amount(),
                    question.rowDate(),
                    question.paymentAmount().currency().getCurrencyCode());
        }

        @Override
        public String toString() {
            return "ClaimAskResponse[" + occurrenceId + "]";
        }
    }

    /** Yes: which hand payment it was. */
    public record ClaimYesRequest(@NotNull UUID paymentId) {}

    /** No: the payment logged now, for its Undo ({@code DELETE /api/debts/{id}/payments/{pid}}). */
    public record ClaimNoResponse(UUID paymentId) {}

    @PostMapping("/api/bill-matches/claims/{occurrenceId}/yes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void claimYes(
            TransportAuthentication caller,
            @PathVariable UUID occurrenceId,
            @Valid @RequestBody ClaimYesRequest body) {
        claimQuestions.yes(caller.userId(), occurrenceId, body.paymentId());
    }

    @PostMapping("/api/bill-matches/claims/{occurrenceId}/no")
    @com.budgetowl.idempotency.web.Idempotent
    ClaimNoResponse claimNo(TransportAuthentication caller, @PathVariable UUID occurrenceId) {
        UUID logged = claimQuestions.no(caller.userId(), occurrenceId);
        return new ClaimNoResponse(logged);
    }

    /**
     * "Was this a payment to {card}?" (#176, G11): a bank row that reads as a card payment and no
     * card's row pairs with, and the cards kept by hand it may have paid. Answered at {@code POST
     * /api/card-payments/from-row/{transactionId}} (Yes, with the card) or {@code
     * .../not-a-card-payment} (No). Absent from a server a release behind.
     *
     * @param amount what left the account, a plain money string
     */
    public record CardPaymentAskResponse(
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            String accountName,
            List<CardChoiceResponse> cards) {

        static CardPaymentAskResponse of(CardPaymentQuestions.Question question) {
            return new CardPaymentAskResponse(
                    question.transactionId(),
                    question.date(),
                    question.amount(),
                    question.currency(),
                    question.payeeName(),
                    question.accountName(),
                    question.cards().stream()
                            .map(card -> new CardChoiceResponse(card.cardId(), card.cardName()))
                            .toList());
        }

        @Override
        public String toString() {
            return "CardPaymentAskResponse[" + transactionId + "]";
        }
    }

    /** A card the row may have paid. */
    public record CardChoiceResponse(UUID cardId, String cardName) {}

    @GetMapping("/api/bills/{billId}/statement-names")
    NamesResponse list(TransportAuthentication caller, @PathVariable UUID billId) {
        return new NamesResponse(
                names.list(caller.userId(), billId).stream().map(NameResponse::of).toList());
    }

    @PutMapping("/api/bills/{billId}/statement-names")
    NamesResponse replace(
            TransportAuthentication caller,
            @PathVariable UUID billId,
            @Valid @RequestBody ReplaceRequest request) {
        List<NameInput> inputs = request.names().stream().map(NameRequest::input).toList();
        return new NamesResponse(
                names.replace(caller.userId(), billId, inputs).stream()
                        .map(NameResponse::of)
                        .toList());
    }

    /**
     * One name changed, the bill's others untouched (#196): the Rules page never rewrites names it
     * is not changing, so one added meanwhile by another member or a sync is kept.
     */
    @PatchMapping("/api/bills/{billId}/statement-names/{nameId}")
    NameResponse edit(
            TransportAuthentication caller,
            @PathVariable UUID billId,
            @PathVariable UUID nameId,
            @Valid @RequestBody NameRequest request) {
        return NameResponse.of(names.edit(caller.userId(), billId, nameId, request.input()));
    }

    /** One name removed, the bill's others untouched (#196). */
    @DeleteMapping("/api/bills/{billId}/statement-names/{nameId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(
            TransportAuthentication caller, @PathVariable UUID billId, @PathVariable UUID nameId) {
        names.delete(caller.userId(), billId, nameId);
    }

    @PostMapping("/api/bills/{billId}/statement-names")
    @ResponseStatus(HttpStatus.CREATED)
    AddResponse add(
            TransportAuthentication caller,
            @PathVariable UUID billId,
            @Valid @RequestBody AddRequest request) {
        StatementNameService.Added added =
                names.add(
                        caller.userId(),
                        billId,
                        new NameInput(
                                request.matchKind(), request.matchText(), request.accountId()),
                        request.transactionId());
        return new AddResponse(NameResponse.of(added.name()), added.decided());
    }

    /**
     * A {@code POST} that writes nothing, so the text a person is typing travels in the body and
     * never in a URL that access logs and referrers keep. Any member, a {@code VIEWER} too.
     */
    @PostMapping("/api/statement-names/preview")
    PreviewResponse preview(
            TransportAuthentication caller, @Valid @RequestBody NameRequest request) {
        StatementNameService.Preview found = names.preview(caller.userId(), request.input());
        return new PreviewResponse(
                found.rows().stream()
                        .map(
                                row ->
                                        new PreviewRow(
                                                row.transactionId(),
                                                row.date(),
                                                row.amount(),
                                                row.payeeName(),
                                                row.accountName()))
                        .toList(),
                found.matched());
    }

    @GetMapping("/api/bill-matches")
    InboxResponse inbox(TransportAuthentication caller) {
        BillMatchInbox.Inbox found = inbox.list(caller.userId());
        return new InboxResponse(
                found.marked().stream()
                        .map(
                                mark ->
                                        new MarkResponse(
                                                mark.id(),
                                                mark.transactionId(),
                                                mark.billId(),
                                                mark.billName(),
                                                mark.dueDate(),
                                                mark.date(),
                                                mark.amount(),
                                                mark.accountName()))
                        .toList(),
                found.asks().stream()
                        .map(
                                ask ->
                                        new AskResponse(
                                                ask.id(),
                                                ask.reason(),
                                                ask.transactionId(),
                                                ask.date(),
                                                ask.amount(),
                                                ask.payeeName(),
                                                ask.accountName(),
                                                ask.choices().stream()
                                                        .map(
                                                                choice ->
                                                                        new ChoiceResponse(
                                                                                choice.billId(),
                                                                                choice.billName(),
                                                                                choice.dueDate(),
                                                                                choice.low(),
                                                                                choice.high(),
                                                                                choice
                                                                                        .amountVaries()))
                                                        .toList(),
                                                CountExtraResponse.of(ask.countExtra())))
                        .toList(),
                found.asksTotal(),
                found.currency(),
                cardExtras.asks(caller.userId()).stream().map(CardExtraResponse::of).toList(),
                cardQuestions.questions(caller.userId()).stream()
                        .map(CardPaymentAskResponse::of)
                        .toList(),
                claimQuestions.questions(caller.userId()).stream()
                        .map(ClaimAskResponse::of)
                        .toList(),
                claimQuestions.heldAsks(caller.userId()).stream()
                        .map(HeldAskResponse::of)
                        .toList());
    }

    @PostMapping("/api/bill-matches/{id}/undo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undo(TransportAuthentication caller, @PathVariable UUID id) {
        inbox.undo(caller.userId(), id);
    }

    @PostMapping("/api/bill-matches/{id}/mark-paid")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markPaid(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody MarkPaidRequest request) {
        inbox.markPaid(
                caller.userId(), id, request.billId(), request.dueDate(), request.countExtra());
    }

    @PostMapping("/api/bill-matches/{id}/not-this-bill")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void notThisBill(TransportAuthentication caller, @PathVariable UUID id) {
        inbox.notThisBill(caller.userId(), id);
    }

    @PostMapping("/api/bill-matches/reviewed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reviewed(TransportAuthentication caller, @Valid @RequestBody ReviewedRequest request) {
        inbox.reviewed(caller.userId(), request.ids());
    }
}
