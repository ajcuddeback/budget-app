package com.budgetowl.bank.web;

import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.InvestmentLinkFlag;
import com.budgetowl.bank.domain.LinkFlag;
import com.budgetowl.bank.domain.LoanLinkFlag;
import com.budgetowl.bank.domain.ProviderFailure;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.bank.service.BankEventService;
import com.budgetowl.bank.service.BankViews;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for bank connections. None carries a token, an access URL or a provider id
 * (control C11). Amounts are strings on the wire.
 */
public final class BankResponses {

    private BankResponses() {}

    public record LinkResponse(
            UUID id,
            UUID accountId,
            String accountName,
            String bankName,
            String bankAccountName,
            LocalDate syncFrom,
            boolean createdAccount,
            LinkFlag flag,
            BigDecimal bankBalance,
            String currency,
            Instant balanceAsOf,
            int unreadableRows,
            int openQuestions,
            int leftOutRows,
            int pendingRows,
            Instant quietSince) {

        static LinkResponse of(BankViews.Link link) {
            Money balance = link.bankBalance();
            return new LinkResponse(
                    link.id(),
                    link.accountId(),
                    link.accountName(),
                    link.bankName(),
                    link.bankAccountName(),
                    link.syncFrom(),
                    link.createdAccount(),
                    link.flag(),
                    balance == null ? null : balance.amount(),
                    balance == null ? null : balance.currency().getCurrencyCode(),
                    link.balanceAsOf(),
                    link.unreadableRows(),
                    link.openQuestions(),
                    link.leftOutRows(),
                    link.pendingRows(),
                    link.quietSince());
        }

        @Override
        public String toString() {
            return "LinkResponse[id=" + id + "]";
        }
    }

    public record ConnectionResponse(
            UUID id,
            ConnectionStatus status,
            SuspendReason suspendReason,
            boolean mine,
            Instant lastSyncAt,
            Instant lastSuccessAt,
            List<String> messages,
            List<LinkResponse> links,
            int openQuestions,
            Instant syncNowAllowedAt,
            String syncNowBlockedReason,
            List<InvestmentLinkResponse> investments,
            LastFailureResponse lastFailure,
            List<LoanLinkResponse> loans,
            Instant nextCheckAt) {

        static ConnectionResponse of(BankViews.Connection view) {
            return new ConnectionResponse(
                    view.id(),
                    view.status(),
                    view.suspendReason(),
                    view.mine(),
                    view.lastSyncAt(),
                    view.lastSuccessAt(),
                    view.messages(),
                    view.links().stream().map(LinkResponse::of).toList(),
                    view.openQuestions(),
                    view.syncNowAllowedAt(),
                    view.syncNowBlockedReason(),
                    view.investments().stream().map(InvestmentLinkResponse::of).toList(),
                    view.lastFailure() == null
                            ? null
                            : new LastFailureResponse(
                                    view.lastFailure().reason(), view.lastFailure().httpStatus()),
                    view.loans().stream().map(LoanLinkResponse::of).toList(),
                    view.nextCheckAt());
        }

        @Override
        public String toString() {
            return "ConnectionResponse[id=" + id + ", status=" + status + "]";
        }
    }

    /**
     * Why the last call to the bank failed (rule 33a); null after a success. A reason and the
     * bank's HTTP status only, never anything the bank wrote.
     */
    public record LastFailureResponse(ProviderFailure reason, Integer httpStatus) {}

    /** A bank account tracked as an investment (#99, rule 32a). */
    public record InvestmentLinkResponse(
            UUID id,
            UUID assetId,
            String assetName,
            String bankName,
            String bankAccountName,
            boolean createdAsset,
            InvestmentLinkFlag flag,
            BigDecimal bankValue,
            String currency,
            Instant valueAsOf,
            int holdingsRead,
            int holdingsSkipped) {

        static InvestmentLinkResponse of(BankViews.InvestmentLink link) {
            return new InvestmentLinkResponse(
                    link.id(),
                    link.assetId(),
                    link.assetName(),
                    link.bankName(),
                    link.bankAccountName(),
                    link.createdAsset(),
                    link.flag(),
                    link.bankValue() == null ? null : link.bankValue().amount(),
                    link.currency(),
                    link.valueAsOf(),
                    link.holdingsRead(),
                    link.holdingsSkipped());
        }

        @Override
        public String toString() {
            return "InvestmentLinkResponse[id=" + id + "]";
        }
    }

    /**
     * @param configured the server has a usable connections key
     * @param enabled the administrator has switched bank connections on (ADR-0077). Added in 0.8.0:
     *     a client that does not know it sees {@code configured} as before
     */
    public record StatusResponse(
            boolean configured,
            boolean acknowledged,
            int acknowledgementVersion,
            int needsYou,
            boolean enabled) {

        static StatusResponse of(BankViews.Status status) {
            return new StatusResponse(
                    status.configured(),
                    status.acknowledged(),
                    status.acknowledgementVersion(),
                    status.needsYou(),
                    status.enabled());
        }
    }

    public record BankAccountResponse(
            String accountKey,
            String bankName,
            String name,
            String lastFour,
            String currency,
            BigDecimal balance,
            Instant balanceAsOf,
            UUID linkId,
            UUID linkedAccountId,
            LocalDate syncFrom,
            UUID suggestedAccountId,
            int syncedElsewhere,
            boolean createdAccount,
            UUID investmentLinkId,
            UUID linkedAssetId,
            UUID loanLinkId,
            UUID linkedDebtId) {

        static BankAccountResponse of(BankViews.BankAccountChoice account) {
            return new BankAccountResponse(
                    account.accountKey(),
                    account.bankName(),
                    account.name(),
                    account.lastFour(),
                    account.currency(),
                    account.balance() == null ? null : account.balance().amount(),
                    account.balanceAsOf(),
                    account.linkId(),
                    account.linkedAccountId(),
                    account.syncFrom(),
                    account.suggestedAccountId(),
                    account.syncedElsewhere(),
                    account.createdAccount(),
                    account.investmentLinkId(),
                    account.linkedAssetId(),
                    account.loanLinkId(),
                    account.linkedDebtId());
        }

        @Override
        public String toString() {
            return "BankAccountResponse[redacted]";
        }
    }

    public record LinkableAccountResponse(
            UUID accountId,
            String name,
            String currency,
            LocalDate defaultSyncFrom,
            boolean openedFromBank,
            LocalDate openedFromBankOn) {

        static LinkableAccountResponse of(BankViews.LinkableAccount account) {
            return new LinkableAccountResponse(
                    account.accountId(),
                    account.name(),
                    account.currency(),
                    account.defaultSyncFrom(),
                    account.openedFromBankOn() != null,
                    account.openedFromBankOn());
        }

        @Override
        public String toString() {
            return "LinkableAccountResponse[accountId=" + accountId + "]";
        }
    }

    /** An investment a bank account may be tracked as (#99). */
    /** A debt a bank loan may keep (#165): an open installment debt, not kept by another. */
    public record LinkableDebtResponse(UUID debtId, String name, String type, String currency) {

        static LinkableDebtResponse of(BankViews.LinkableDebt debt) {
            return new LinkableDebtResponse(
                    debt.debtId(), debt.name(), debt.type(), debt.currency());
        }

        @Override
        public String toString() {
            return "LinkableDebtResponse[debtId=" + debtId + "]";
        }
    }

    /** A bank loan tracked as a debt (#165, rule 32b). {@code bankBalance} is what is owed. */
    public record LoanLinkResponse(
            UUID id,
            UUID debtId,
            String debtName,
            String bankName,
            String bankAccountName,
            boolean createdDebt,
            LoanLinkFlag flag,
            BigDecimal bankBalance,
            String currency,
            Instant balanceAsOf) {

        static LoanLinkResponse of(BankViews.LoanLink link) {
            return new LoanLinkResponse(
                    link.id(),
                    link.debtId(),
                    link.debtName(),
                    link.bankName(),
                    link.bankAccountName(),
                    link.createdDebt(),
                    link.flag(),
                    link.bankBalance() == null ? null : link.bankBalance().amount(),
                    link.currency(),
                    link.balanceAsOf());
        }

        @Override
        public String toString() {
            return "LoanLinkResponse[id=" + id + "]";
        }
    }

    public record LinkableInvestmentResponse(UUID assetId, String name, String currency) {

        static LinkableInvestmentResponse of(BankViews.LinkableInvestment investment) {
            return new LinkableInvestmentResponse(
                    investment.assetId(), investment.name(), investment.currency());
        }

        @Override
        public String toString() {
            return "LinkableInvestmentResponse[assetId=" + assetId + "]";
        }
    }

    public record ProviderListResponse(
            List<BankAccountResponse> accounts,
            List<LinkableAccountResponse> linkableAccounts,
            List<String> messages,
            List<LinkableInvestmentResponse> linkableInvestments,
            Instant listedAt,
            List<LinkableDebtResponse> linkableDebts) {

        static ProviderListResponse of(BankViews.ProviderList list) {
            return new ProviderListResponse(
                    list.accounts().stream().map(BankAccountResponse::of).toList(),
                    list.linkableAccounts().stream().map(LinkableAccountResponse::of).toList(),
                    list.messages(),
                    list.linkableInvestments().stream()
                            .map(LinkableInvestmentResponse::of)
                            .toList(),
                    list.listedAt(),
                    list.linkableDebts().stream().map(LinkableDebtResponse::of).toList());
        }

        @Override
        public String toString() {
            return "ProviderListResponse[accounts=" + accounts.size() + "]";
        }
    }

    /** {@code notMoved} is the ids of {@code notMovedRows}, kept for clients that read only it. */
    public record SavedResponse(
            ConnectionResponse connection,
            int moved,
            List<UUID> notMoved,
            List<NotMovedResponse> notMovedRows) {

        @Override
        public String toString() {
            return "SavedResponse[moved=" + moved + "]";
        }
    }

    public record NotMovedResponse(
            UUID id,
            LocalDate date,
            String payee,
            BigDecimal amount,
            String currency,
            BankViews.Held reason) {

        static NotMovedResponse of(BankViews.NotMoved row) {
            return new NotMovedResponse(
                    row.id(),
                    row.date(),
                    row.payee(),
                    row.amount().amount(),
                    row.amount().currency().getCurrencyCode(),
                    row.reason());
        }

        @Override
        public String toString() {
            return "NotMovedResponse[id=" + id + ", reason=" + reason + "]";
        }
    }

    public record CandidateResponse(
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String payeeName,
            boolean adoptsDate,
            boolean adoptsPayee,
            boolean sameOffered,
            boolean adoptsAmount,
            String amountHeldBy) {

        static CandidateResponse of(BankViews.Candidate candidate) {
            return candidate == null
                    ? null
                    : new CandidateResponse(
                            candidate.transactionId(),
                            candidate.date(),
                            candidate.amount().amount(),
                            candidate.payeeName(),
                            candidate.adoptsDate(),
                            candidate.adoptsPayee(),
                            candidate.sameOffered(),
                            candidate.adoptsAmount(),
                            candidate.amountHeldBy());
        }

        @Override
        public String toString() {
            return "CandidateResponse[transactionId=" + transactionId + "]";
        }
    }

    public record QuestionResponse(
            UUID id,
            UUID connectionId,
            UUID linkId,
            UUID accountId,
            String accountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            String note,
            CandidateResponse match,
            UUID bankRowId,
            String matchToken,
            Instant createdAt) {

        static QuestionResponse of(BankViews.Question question) {
            return new QuestionResponse(
                    question.id(),
                    question.connectionId(),
                    question.linkId(),
                    question.accountId(),
                    question.accountName(),
                    question.date(),
                    question.amount().amount(),
                    question.amount().currency().getCurrencyCode(),
                    question.payeeName(),
                    question.note(),
                    CandidateResponse.of(question.match()),
                    question.bankRowId(),
                    question.matchToken(),
                    question.createdAt());
        }

        @Override
        public String toString() {
            return "QuestionResponse[id=" + id + "]";
        }
    }

    public record AnswerResponse(String answer, UUID transactionId) {}

    /** One connection event. Ids, an actor (null for the schedule) and counts. */
    public record EventResponse(
            long id,
            UUID householdId,
            UUID connectionId,
            UUID actorUserId,
            String event,
            Instant occurredAt,
            int written,
            int skipped,
            int held,
            int rejected) {

        static EventResponse of(BankEventService.Event event) {
            return new EventResponse(
                    event.id(),
                    event.householdId(),
                    event.connectionId(),
                    event.actorUserId(),
                    event.event(),
                    event.occurredAt(),
                    event.written(),
                    event.skipped(),
                    event.held(),
                    event.rejected());
        }
    }
}
