package com.budgetowl.bankmatch.web;

import com.budgetowl.bankmatch.service.BankRows;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response of {@code POST /api/bank-candidates}. */
public final class BankCandidateDtos {

    private static final String SIGNED_AMOUNT = "^-?\\d{1,15}(\\.\\d{1,4})?$";

    private BankCandidateDtos() {}

    /** Up to two legs for each of five cards in a lump sum. */
    public record BankCandidatesRequest(
            @NotEmpty @Size(max = 10) List<@NotNull @Valid LegRequest> legs) {}

    /**
     * @param amount signed: negative is money leaving the account
     * @param date the action's date
     */
    public record LegRequest(
            @NotNull UUID accountId,
            @NotNull
                    @Pattern(
                            regexp = SIGNED_AMOUNT,
                            message = "must be a decimal with at most 4 decimal places")
                    String amount,
            @NotNull LocalDate date) {

        @Override
        public String toString() {
            return "LegRequest[accountId=" + accountId + ", date=" + date + "]";
        }
    }

    public record BankCandidatesResponse(List<LegResponse> legs) {

        static BankCandidatesResponse of(List<BankRows.LegCandidates> found) {
            return new BankCandidatesResponse(
                    found.stream()
                            .map(
                                    leg ->
                                            new LegResponse(
                                                    leg.accountId(),
                                                    leg.candidates().stream()
                                                            .map(CandidateResponse::of)
                                                            .toList()))
                            .toList());
        }
    }

    public record LegResponse(UUID accountId, List<CandidateResponse> candidates) {}

    /** The id is for hiding the same row in another list; a commit sends only {@code token}. */
    public record CandidateResponse(
            String token,
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            String note) {

        static CandidateResponse of(BankRows.Candidate candidate) {
            var row = candidate.row();
            return new CandidateResponse(
                    candidate.token(),
                    row.id(),
                    row.date(),
                    row.amount().amount(),
                    row.amount().currency().getCurrencyCode(),
                    row.payeeName(),
                    row.note());
        }

        @Override
        public String toString() {
            return "CandidateResponse[transactionId=" + transactionId + "]";
        }
    }
}
