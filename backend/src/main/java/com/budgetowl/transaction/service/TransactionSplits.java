package com.budgetowl.transaction.service;

import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionSplit;
import com.budgetowl.transaction.persistence.SplitLineRow;
import com.budgetowl.transaction.persistence.TransactionSplitRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Splitting one transaction across categories (#96, docs/features/transactions.md rules 12–19).
 *
 * <p>A split labels money and never moves it: the transaction keeps its amount and its account's
 * balance, and its lines add up to that amount exactly. While it is split the transaction has no
 * category of its own, so there is one answer to "where did this go" and not two that can disagree.
 * The deferred trigger {@code tg_transaction_splits_add_up} (V85) refuses at commit anything this
 * class would refuse, whatever path wrote it.
 *
 * <p>The caller has already proved the transaction is the actor's household's and that the actor
 * may write it.
 */
@Component
public class TransactionSplits {

    public static final int MIN_LINES = 2;
    public static final int MAX_LINES = 20;

    private final TransactionSplitRepository splits;
    private final CategoryRepository categories;
    private final EnvelopeEntryRepository envelopeEntries;
    private final CardCashBackRepository cashBacks;
    private final InvestmentMoveRepository investmentMoves;

    public TransactionSplits(
            TransactionSplitRepository splits,
            CategoryRepository categories,
            EnvelopeEntryRepository envelopeEntries,
            CardCashBackRepository cashBacks,
            InvestmentMoveRepository investmentMoves) {
        this.splits = splits;
        this.categories = categories;
        this.envelopeEntries = envelopeEntries;
        this.cashBacks = cashBacks;
        this.investmentMoves = investmentMoves;
    }

    /** One line as the caller asked for it: a category or none, and a signed amount as typed. */
    public record SplitLine(UUID categoryId, String amount) {
        @Override
        public String toString() {
            return "SplitLine[categoryId=" + categoryId + "]";
        }
    }

    /** The lines of each split transaction among {@code transactionIds}, in the order entered. */
    public Map<UUID, List<SplitLineRow>> linesOf(
            UUID householdId, Collection<UUID> transactionIds) {
        Map<UUID, List<SplitLineRow>> byTransaction = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return byTransaction;
        }
        for (SplitLineRow line : splits.linesOf(householdId, transactionIds)) {
            byTransaction.computeIfAbsent(line.transactionId(), id -> new ArrayList<>()).add(line);
        }
        return byTransaction;
    }

    public boolean isSplit(Transaction transaction) {
        return splits.existsByHouseholdIdAndTransactionId(
                transaction.householdId(), transaction.id());
    }

    /**
     * Refuses an act that would treat the whole of a split transaction as one thing: putting it in
     * an envelope, pairing it into a transfer, or claiming it as cash back.
     *
     * @throws ConflictException {@code transaction-split}
     */
    public void requireNotSplit(Transaction transaction) {
        if (isSplit(transaction)) {
            throw split("this transaction is split across categories; unsplit it first", null);
        }
    }

    /**
     * Refuses a new amount on a split transaction from anything that rewrites it whole (a bill
     * payment, a plan item, a paycheck): its lines would no longer add up, and only a person can
     * say how to share the difference out. The same amount is no change and passes.
     *
     * @throws ConflictException {@code transaction-split}
     */
    public void requireAmountKept(Transaction transaction, Money amount) {
        if (transaction.amount().compareTo(amount.amount()) != 0) {
            requireNotADebtPaymentsMoney(transaction);
            requireNotSplit(transaction);
        }
    }

    /**
     * Whether a debt payment names this row as its money (#170, "Match to a bill or debt"), so its
     * amount, its sign and its month are the payment's. A row a payment recorded itself is not:
     * that payment keeps the row in step with it.
     */
    public boolean paysADebt(Transaction transaction) {
        return splits.isDebtPayment(transaction.householdId(), transaction.id());
    }

    /**
     * Refuses anything that would give a row a debt payment names a new amount or sign, or make it
     * something else (a transfer leg): <b>the one guard every such write asks</b>, so the next one
     * cannot forget it. The caller holds the row's lock.
     *
     * @throws ConflictException {@code transaction-pays-a-debt}
     */
    public void requireNotADebtPaymentsMoney(Transaction transaction) {
        if (paysADebt(transaction)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_PAYS_A_DEBT,
                    "a debt payment counts this transaction; remove the payment to change it");
        }
    }

    /**
     * Refuses moving a row a debt payment names into another month: the payment's month is its
     * interest month and its planned extra's. A day in the same month is no change to it.
     *
     * @throws ConflictException {@code transaction-pays-a-debt}
     */
    public void requireMonthKept(Transaction transaction, java.time.LocalDate date) {
        if (!java.time.YearMonth.from(date).equals(java.time.YearMonth.from(transaction.date()))) {
            requireNotADebtPaymentsMoney(transaction);
        }
    }

    /**
     * Replaces the transaction's lines with {@code lines}, judged against its amount as it now
     * stands, and clears its own category.
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code splits}, for fewer
     *     than two or more than twenty lines or a line that is zero, of the other sign or more
     *     precise than four places; {@code split-sum-mismatch} when they do not add up, with the
     *     remainder
     * @throws ConflictException {@code transfer-leg-not-separate}, {@code balance-correction-fixed}
     *     or {@code transaction-split} for a row that cannot be split
     * @throws NotFoundException for a category that is not the household's
     */
    public void split(Transaction transaction, Currency currency, List<SplitLine> lines) {
        requireSplittable(transaction);
        if (lines.size() < MIN_LINES || lines.size() > MAX_LINES) {
            throw invalid("a split has " + MIN_LINES + " to " + MAX_LINES + " lines", "count");
        }
        BigDecimal total = transaction.amount();
        List<BigDecimal> amounts = new ArrayList<>(lines.size());
        BigDecimal sum = BigDecimal.ZERO;
        for (SplitLine line : lines) {
            BigDecimal amount =
                    AmountText.parse(line.amount(), currency, AmountText.Sign.NON_ZERO, "splits")
                            .amount();
            if (amount.signum() != total.signum()) {
                throw invalid("each line has the transaction's direction", "sign");
            }
            amounts.add(amount);
            sum = sum.add(amount);
        }
        if (sum.compareTo(total) != 0) {
            throw new InvalidRequestException(
                    ErrorCode.SPLIT_SUM_MISMATCH,
                    "the lines do not add up to the amount",
                    Map.of("remainder", total.subtract(sum).setScale(Money.SCALE).toPlainString()));
        }
        requireCategories(transaction.householdId(), lines);

        splits.deleteLines(transaction.householdId(), transaction.id());
        transaction.fileUnder(null);
        for (int position = 0; position < lines.size(); position++) {
            splits.save(
                    TransactionSplit.of(
                            transaction,
                            position,
                            lines.get(position).categoryId(),
                            amounts.get(position)));
        }
    }

    /** Removes the lines, if there are any. The caller sets the category to return to. */
    public void unsplit(Transaction transaction) {
        splits.deleteLines(transaction.householdId(), transaction.id());
    }

    private void requireSplittable(Transaction transaction) {
        if (transaction.isTransfer()) {
            throw new ConflictException(
                    ErrorCode.TRANSFER_LEG_NOT_SEPARATE, "a transfer leg has no category to split");
        }
        if (transaction.isBalanceCorrection()) {
            throw new ConflictException(
                    ErrorCode.BALANCE_CORRECTION_FIXED, "a balance correction cannot be split");
        }
        UUID householdId = transaction.householdId();
        if (envelopeEntries.findByTransaction(householdId, transaction.id()).isPresent()) {
            throw split("an envelope holds the whole of this transaction", "envelope");
        }
        if (cashBacks.existsByHouseholdIdAndTransactionId(householdId, transaction.id())) {
            throw split("this transaction is a card's cash back", "cash-back");
        }
        // A debt payment that names the row (#170) counted the loan down by all of it.
        if (splits.isDebtPayment(householdId, transaction.id())) {
            throw split("a debt payment holds the whole of this transaction", "debt-payment");
        }
        // Money moved to or from an investment (#161) is neither spending nor income as a whole,
        // so there is no category to share out. Take it out of the investment first.
        if (investmentMoves.existsByHouseholdIdAndTransactionId(householdId, transaction.id())) {
            throw split("this transaction is money moved to or from an investment", "investment");
        }
    }

    private void requireCategories(UUID householdId, List<SplitLine> lines) {
        Set<UUID> wanted = new HashSet<>();
        lines.stream().map(SplitLine::categoryId).filter(Objects::nonNull).forEach(wanted::add);
        if (wanted.isEmpty()) {
            return;
        }
        Set<UUID> found = new HashSet<>();
        categories.findAllByHouseholdIdAndIdIn(householdId, wanted).stream()
                .map(Category::id)
                .forEach(found::add);
        if (!found.equals(wanted)) {
            throw new NotFoundException("no such category");
        }
    }

    private static ConflictException split(String detail, String reason) {
        return reason == null
                ? new ConflictException(ErrorCode.TRANSACTION_SPLIT, detail)
                : new ConflictException(
                        ErrorCode.TRANSACTION_SPLIT, detail, Map.of("reason", reason));
    }

    private static InvalidRequestException invalid(String message, String reason) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, message, Map.of("field", "splits", "reason", reason));
    }
}
