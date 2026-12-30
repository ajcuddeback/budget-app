package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.InvestmentLinkFlag;
import com.budgetowl.bank.domain.LinkFlag;
import com.budgetowl.bank.domain.LoanLinkFlag;
import com.budgetowl.bank.domain.ProviderFailure;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.common.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the services report. Names and amounts are redacted from every {@code toString}. */
public final class BankViews {

    private BankViews() {}

    /**
     * @param configured a usable connections key
     * @param enabled the administrator's switch (ADR-0077)
     */
    public record Status(
            boolean configured,
            boolean acknowledged,
            int acknowledgementVersion,
            int needsYou,
            boolean enabled) {}

    public record Connection(
            UUID id,
            ConnectionStatus status,
            SuspendReason suspendReason,
            boolean mine,
            Instant lastSyncAt,
            Instant lastSuccessAt,
            List<String> messages,
            List<Link> links,
            int openQuestions,
            Instant syncNowAllowedAt,
            String syncNowBlockedReason,
            List<InvestmentLink> investments,
            LastFailure lastFailure,
            List<LoanLink> loans,
            Instant nextCheckAt) {

        /** Before #174: no next check. */
        public Connection(
                UUID id,
                ConnectionStatus status,
                SuspendReason suspendReason,
                boolean mine,
                Instant lastSyncAt,
                Instant lastSuccessAt,
                List<String> messages,
                List<Link> links,
                int openQuestions,
                Instant syncNowAllowedAt,
                String syncNowBlockedReason,
                List<InvestmentLink> investments,
                LastFailure lastFailure,
                List<LoanLink> loans) {
            this(
                    id,
                    status,
                    suspendReason,
                    mine,
                    lastSyncAt,
                    lastSuccessAt,
                    messages,
                    links,
                    openQuestions,
                    syncNowAllowedAt,
                    syncNowBlockedReason,
                    investments,
                    lastFailure,
                    loans,
                    null);
        }

        /** Before #165: no loans. */
        public Connection(
                UUID id,
                ConnectionStatus status,
                SuspendReason suspendReason,
                boolean mine,
                Instant lastSyncAt,
                Instant lastSuccessAt,
                List<String> messages,
                List<Link> links,
                int openQuestions,
                Instant syncNowAllowedAt,
                String syncNowBlockedReason,
                List<InvestmentLink> investments,
                LastFailure lastFailure) {
            this(
                    id,
                    status,
                    suspendReason,
                    mine,
                    lastSyncAt,
                    lastSuccessAt,
                    messages,
                    links,
                    openQuestions,
                    syncNowAllowedAt,
                    syncNowBlockedReason,
                    investments,
                    lastFailure,
                    List.of());
        }

        /** Before rule 33a: no failure to show. */
        public Connection(
                UUID id,
                ConnectionStatus status,
                SuspendReason suspendReason,
                boolean mine,
                Instant lastSyncAt,
                Instant lastSuccessAt,
                List<String> messages,
                List<Link> links,
                int openQuestions,
                Instant syncNowAllowedAt,
                String syncNowBlockedReason,
                List<InvestmentLink> investments) {
            this(
                    id,
                    status,
                    suspendReason,
                    mine,
                    lastSyncAt,
                    lastSuccessAt,
                    messages,
                    links,
                    openQuestions,
                    syncNowAllowedAt,
                    syncNowBlockedReason,
                    investments,
                    null);
        }

        @Override
        public String toString() {
            return "Connection[id=" + id + ", status=" + status + "]";
        }
    }

    /**
     * Why the last call to the bank failed, since the last success (rule 33a).
     *
     * @param httpStatus the status the bank answered with, when it answered with one
     */
    public record LastFailure(ProviderFailure reason, Integer httpStatus) {}

    /**
     * A bank account tracked as an investment (#99, rule 32a): no rows, a value each sync.
     *
     * @param bankValue the investment's value as the bank last gave it, in its currency
     * @param holdingsRead how many holdings the last sync applied
     * @param holdingsSkipped how many it could not read
     */
    public record InvestmentLink(
            UUID id,
            UUID assetId,
            String assetName,
            String bankName,
            String bankAccountName,
            boolean createdAsset,
            InvestmentLinkFlag flag,
            Money bankValue,
            String currency,
            Instant valueAsOf,
            int holdingsRead,
            int holdingsSkipped) {

        @Override
        public String toString() {
            return "InvestmentLink[id=" + id + "]";
        }
    }

    public record Link(
            UUID id,
            UUID accountId,
            String accountName,
            String bankName,
            String bankAccountName,
            LocalDate syncFrom,
            boolean createdAccount,
            LinkFlag flag,
            Money bankBalance,
            Instant balanceAsOf,
            int unreadableRows,
            int openQuestions,
            int leftOutRows,
            int pendingRows,
            Instant quietSince) {

        @Override
        public String toString() {
            return "Link[id=" + id + "]";
        }
    }

    /** One account at the bank, as the Link accounts screen offers it. */
    public record BankAccountChoice(
            String accountKey,
            String bankName,
            String name,
            String lastFour,
            String currency,
            Money balance,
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

        @Override
        public String toString() {
            return "BankAccountChoice[redacted]";
        }
    }

    /** A debt a bank loan may keep: an open installment one, not kept by another (#165). */
    public record LinkableDebt(UUID debtId, String name, String type, String currency) {

        @Override
        public String toString() {
            return "LinkableDebt[debtId=" + debtId + "]";
        }
    }

    /**
     * A bank loan tracked as a debt (#165, rule 32b): no rows, the debt's balance each sync.
     *
     * @param bankBalance what the bank last said is owed, never negative
     */
    public record LoanLink(
            UUID id,
            UUID debtId,
            String debtName,
            String bankName,
            String bankAccountName,
            boolean createdDebt,
            LoanLinkFlag flag,
            Money bankBalance,
            String currency,
            Instant balanceAsOf) {

        @Override
        public String toString() {
            return "LoanLink[id=" + id + "]";
        }
    }

    /** An investment a bank account may be tracked as: not sold, not linked (#99). */
    public record LinkableInvestment(UUID assetId, String name, String currency) {

        @Override
        public String toString() {
            return "LinkableInvestment[assetId=" + assetId + "]";
        }
    }

    /**
     * A Nightjar Budget account that may be linked, and the sync-from date it would get (rule 8).
     */
    public record LinkableAccount(
            UUID accountId,
            String name,
            String currency,
            LocalDate defaultSyncFrom,
            LocalDate openedFromBankOn) {

        @Override
        public String toString() {
            return "LinkableAccount[accountId=" + accountId + "]";
        }
    }

    public record ProviderList(
            List<BankAccountChoice> accounts,
            List<LinkableAccount> linkableAccounts,
            List<String> messages,
            List<LinkableInvestment> linkableInvestments,
            Instant listedAt,
            List<LinkableDebt> linkableDebts) {

        @Override
        public String toString() {
            return "ProviderList[accounts=" + accounts.size() + "]";
        }
    }

    public record Saved(Connection connection, int moved, List<NotMoved> notMoved) {}

    /** Why a synced row stayed where it was. */
    public enum Held {
        CURRENCY,
        TRANSFER,
        RECONCILED,
        /** A bill, debt, goal, envelope, income, card payment or holding records it. */
        ATTACHED
    }

    /** A synced row a relink left in its account, to fix by hand. */
    public record NotMoved(UUID id, LocalDate date, String payee, Money amount, Held reason) {

        @Override
        public String toString() {
            return "NotMoved[id=" + id + ", reason=" + reason + "]";
        }
    }

    public record Question(
            UUID id,
            UUID connectionId,
            UUID linkId,
            UUID accountId,
            String accountName,
            LocalDate date,
            Money amount,
            String payeeName,
            String note,
            Candidate match,
            UUID bankRowId,
            String matchToken,
            Instant createdAt) {

        @Override
        public String toString() {
            return "Question[id=" + id + "]";
        }
    }

    /**
     * The recorded row a held one resembles, as it is now.
     *
     * @param adoptsAmount Same one takes the bank's amount, which is not this row's (rule 22a)
     * @param amountHeldBy what keeps this row's amount, when the bank's differs: {@code BILL},
     *     {@code DEBT}, {@code GOAL}, {@code PAYCHECK}, {@code CARD}, {@code TRANSFER}, {@code
     *     RECONCILED}, {@code SPLIT}, {@code INVESTMENT} or {@code OTHER}. Same one is then not
     *     offered. Null otherwise
     */
    public record Candidate(
            UUID transactionId,
            LocalDate date,
            Money amount,
            String payeeName,
            boolean adoptsDate,
            boolean adoptsPayee,
            boolean sameOffered,
            boolean adoptsAmount,
            String amountHeldBy) {

        @Override
        public String toString() {
            return "Candidate[transactionId=" + transactionId + "]";
        }
    }

    public record Questions(
            List<Question> content, int page, int size, long totalElements, int totalPages) {}
}
