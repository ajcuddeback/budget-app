package com.budgetowl.bankpair.web;

import com.budgetowl.bankpair.service.BankPairService;
import com.budgetowl.transaction.service.TransactionView;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response bodies for {@code /api/bank-pairs} (ADR-0082). */
public final class BankPairDtos {

    private BankPairDtos() {}

    /**
     * @param answer {@code PAIR}, {@code NONE} or {@code OUTSIDE}
     * @param withTransactionId the candidate chosen, for {@code PAIR}
     */
    public record AnswerRequest(
            @NotNull @Pattern(regexp = "PAIR|NONE|OUTSIDE") String answer,
            UUID withTransactionId) {}

    /** The notices the batched line counted; at most as many as the overview lists. */
    public record DismissRequest(@NotNull @Size(min = 1, max = 50) List<@NotNull UUID> ids) {}

    public record AnswerResponse(String answer, UUID transferGroupId) {

        static AnswerResponse of(BankPairService.Answered done) {
            return new AnswerResponse(done.answer().name(), done.transferGroupId());
        }
    }

    /** One synced row, as a question or a notice shows it. */
    public record RowResponse(
            UUID transactionId,
            UUID accountId,
            String accountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            String note) {

        static RowResponse of(TransactionView view) {
            return new RowResponse(
                    view.id(),
                    view.accountId(),
                    view.accountName(),
                    view.date(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.payeeName(),
                    view.note());
        }

        @Override
        public String toString() {
            return "RowResponse[transactionId=" + transactionId + "]";
        }
    }

    /**
     * An automatic pair. {@code amount} is what arrived, positive; {@code cardPayment} is true when
     * the money went from a bank account into a card.
     */
    public record PairedResponse(
            UUID id,
            UUID transferGroupId,
            BigDecimal amount,
            String currency,
            boolean cardPayment,
            RowResponse from,
            RowResponse to,
            Instant createdAt) {

        static PairedResponse of(BankPairService.Notice notice) {
            return new PairedResponse(
                    notice.pair().id(),
                    notice.pair().transferGroupId(),
                    notice.in().amount().amount(),
                    notice.in().amount().currency().getCurrencyCode(),
                    notice.card(),
                    RowResponse.of(notice.out()),
                    RowResponse.of(notice.in()),
                    notice.pair().createdAt());
        }
    }

    /**
     * "Which account paid this?": the row, and its candidates closest date first. {@code kind} is
     * {@code WHICH_ACCOUNT}, or {@code IS_TRANSFER} for "Is this a transfer to {account}?": money
     * that left a bank account, with its one candidate in another (2026-12-30; absent before, which
     * reads as {@code WHICH_ACCOUNT}).
     */
    public record QuestionResponse(RowResponse row, List<RowResponse> candidates, String kind) {

        static QuestionResponse of(BankPairService.Question question) {
            return new QuestionResponse(
                    RowResponse.of(question.row()),
                    question.candidates().stream().map(RowResponse::of).toList(),
                    question.transfer() ? "IS_TRANSFER" : "WHICH_ACCOUNT");
        }
    }

    /**
     * A card payment with nothing to match: {@code WAITING} until {@code askFrom}, then {@code
     * ASK}. {@code side} is {@code CARD} for the card's arriving side, waiting for the bank's, and
     * {@code BANK} for a bank's leaving side waiting for a linked card's, which is only ever {@code
     * WAITING} (2026-12-30; absent before, which reads as {@code CARD}).
     */
    public record WaitingResponse(RowResponse row, String state, LocalDate askFrom, String side) {

        static WaitingResponse of(BankPairService.Waiting waiting) {
            return new WaitingResponse(
                    RowResponse.of(waiting.row()),
                    waiting.state().name(),
                    waiting.askFrom(),
                    waiting.row().amount().amount().signum() > 0 ? "CARD" : "BANK");
        }
    }

    /**
     * The likely other half of a synced row, nearest date first, each as the ledger lists it: the
     * hand pairing lists these first, tagged <em>Same amount</em>, and preselects none.
     */
    public record SuggestionsResponse(
            List<com.budgetowl.transaction.web.TransactionResponses.TransactionResponse>
                    suggestions) {}

    public record OverviewResponse(
            List<PairedResponse> paired,
            List<QuestionResponse> questions,
            List<WaitingResponse> waiting) {

        static OverviewResponse of(BankPairService.Overview overview) {
            return new OverviewResponse(
                    overview.paired().stream().map(PairedResponse::of).toList(),
                    overview.questions().stream().map(QuestionResponse::of).toList(),
                    overview.waiting().stream().map(WaitingResponse::of).toList());
        }
    }
}
