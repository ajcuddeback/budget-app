package com.budgetowl.income.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One paycheck somebody marked received, with what really arrived (ADR-0044).
 *
 * <p><b>A row exists only once a paycheck is received</b>, as for a bill occurrence (ADR-0032): a
 * paycheck with no row counts its plan figure. Its identity is {@code (incomeSourceId, payDate)}.
 *
 * <p>A plan fact, not a transaction (ADR-0025). The deposit it names, if any, is the record of the
 * money; this is the household saying which paycheck it was.
 */
@Entity
@Table(name = "income_receipts")
public class IncomeReceipt implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "income_source_id", nullable = false, updatable = false)
    private UUID incomeSourceId;

    @Column(name = "pay_date", nullable = false, updatable = false)
    private LocalDate payDate;

    @Column(name = "received_amount", nullable = false)
    private BigDecimal receivedAmount;

    @Column(name = "transaction_id")
    private UUID transactionId;

    /** True when marking it received wrote {@code transactionId} (#87); false for a mere link. */
    @Column(name = "recorded_transaction", nullable = false)
    private boolean recordedTransaction;

    /**
     * While a deposit fills a paycheck that was received with none (#116): the amount it was
     * received at, so unlinking the deposit puts it back. Null for every other receipt (V83).
     */
    @Column(name = "received_before_fill")
    private BigDecimal receivedBeforeFill;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected IncomeReceipt() {
        // Hibernate, and of().
    }

    public static IncomeReceipt of(IncomeSource source, LocalDate payDate) {
        Objects.requireNonNull(source, "source");
        IncomeReceipt receipt = new IncomeReceipt();
        receipt.householdId = source.householdId();
        receipt.incomeSourceId = source.id();
        receipt.payDate = Objects.requireNonNull(payDate, "payDate");
        return receipt;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID incomeSourceId() {
        return incomeSourceId;
    }

    public LocalDate payDate() {
        return payDate;
    }

    public BigDecimal receivedAmount() {
        return receivedAmount;
    }

    public Optional<UUID> transactionId() {
        return Optional.ofNullable(transactionId);
    }

    /**
     * Whether receiving this paycheck wrote its deposit, so undoing it deletes that transaction. A
     * deposit deleted from the ledger takes the flag with it (the database clears it).
     */
    public boolean recordedTransaction() {
        return recordedTransaction && transactionId != null;
    }

    public long version() {
        return version;
    }

    /**
     * @param transactionId the deposit, or null. {@code ux_income_receipts_transaction_id} refuses
     *     one that already records another paycheck
     * @param recorded whether this receipt wrote that deposit itself (never true without one)
     */
    public void receive(Money amount, UUID transactionId, boolean recorded, Currency baseCurrency) {
        Objects.requireNonNull(amount, "receivedAmount");
        if (!amount.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "income is denominated in the household's base currency");
        }
        if (amount.isNegative()) {
            throw new IllegalArgumentException("a received amount cannot be negative");
        }
        if (recorded && transactionId == null) {
            throw new IllegalArgumentException("a recorded deposit names its transaction");
        }
        this.receivedAmount = amount.amount();
        this.transactionId = transactionId;
        this.recordedTransaction = recorded;
        // A re-statement replaces whatever a fill did, so there is nothing left to put back.
        this.receivedBeforeFill = null;
    }

    /**
     * Follows its deposit after the row was edited in Transactions (#176): the received amount is
     * the row's. A fill stays a fill, so unlinking still puts back what it had.
     */
    public void followDeposit(Money amount, Currency baseCurrency) {
        if (transactionId == null) {
            throw new IllegalStateException("only a receipt with a deposit follows it");
        }
        if (!amount.currency().equals(baseCurrency) || !amount.isPositive()) {
            throw new IllegalArgumentException("a deposit is money in, in the base currency");
        }
        this.receivedAmount = amount.amount();
    }

    /** Whether a deposit filled this receipt, which had none (#116), so unlinking puts it back. */
    public boolean isFill() {
        return receivedBeforeFill != null && transactionId != null;
    }

    /**
     * Remembers that the deposit just linked filled a receipt received at {@code before} with no
     * deposit (#116). Called after the link is written.
     */
    public void filledFrom(BigDecimal before) {
        if (transactionId == null || recordedTransaction) {
            throw new IllegalStateException("only a linked deposit fills a receipt");
        }
        this.receivedBeforeFill = Objects.requireNonNull(before, "before");
    }

    /**
     * Unlinks the deposit that filled this receipt: it is received again, with no deposit, at the
     * amount it was received at before (ADR-0045: undo removes only what it recorded).
     */
    public void unfill() {
        if (!isFill()) {
            throw new IllegalStateException("only a filled receipt is put back");
        }
        this.receivedAmount = receivedBeforeFill;
        this.receivedBeforeFill = null;
        this.transactionId = null;
        this.recordedTransaction = false;
    }
}
