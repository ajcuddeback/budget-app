package com.budgetowl.bill.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * What a household recorded about one bill in one period.
 *
 * <p><b>A row exists only once somebody has recorded something</b> (ADR-0032). A period nobody has
 * touched has no rows and reads exactly like one where every occurrence is still {@code DUE} — that
 * equivalence is what makes a scheduler unnecessary, and what keeps an instance correct after a
 * month switched off.
 *
 * <p>Its real identity is {@code (billId, period)}, enforced by {@code
 * ux_bill_occurrences_bill_period}. The surrogate id exists for Hibernate; the API addresses the
 * natural key, because that URL is valid before anything exists at it.
 *
 * <p><b>The due date and expected amount are copied in, not read back from the bill.</b> A period
 * somebody settled keeps the figures it was settled against: editing a bill is not retrospective
 * for a month that is already answered.
 */
@Entity
@Table(name = "bill_occurrences")
public class BillOccurrence implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "bill_id", nullable = false, updatable = false)
    private UUID billId;

    @Column(name = "period", nullable = false, updatable = false)
    private LocalDate period;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "expected_amount", nullable = false)
    private BigDecimal expectedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private OccurrenceStatus status;

    @Column(name = "actual_amount")
    private BigDecimal actualAmount;

    @Column(name = "paid_date")
    private LocalDate paidDate;

    @Column(name = "transaction_id")
    private UUID transactionId;

    /**
     * Whether marking this paid wrote its transaction ("Paid from"). Un-paying deletes such a
     * transaction, and never one that was merely linked.
     */
    @Column(name = "recorded_transaction", nullable = false)
    private boolean recordedTransaction;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_source", nullable = false)
    private StatusSource statusSource = StatusSource.MANUAL;

    /**
     * The card payment (its transfer's {@code transfer_group_id}) that marked this occurrence paid
     * automatically (V51, ADR-0058), while the status is still that auto match. Cleared by anything
     * that sets the status, so undoing the card payment never touches what a person said.
     */
    @Column(name = "card_payment_transfer_group_id")
    private UUID cardPaymentTransferGroupId;

    /**
     * An automatic mark held the debt's pay-down back for a payment logged by hand that claims this
     * date or may (V95, #176). Needs you asks about it while no payment answers it; deleting that
     * hand payment records the bank's. Cleared with the paid fields.
     */
    @Column(name = "debt_payment_held", nullable = false)
    private boolean debtPaymentHeld;

    /**
     * What the bill's fund paid of this payment (ADR-0093, D7), stored at payment and never more
     * than the fund held then or than was paid. Null when the bill was not saving up, and on every
     * unpaid row.
     */
    @Column(name = "fund_covered")
    private BigDecimal fundCovered;

    /**
     * The move back from savings this payment recorded or linked: its leg arriving in the paid-from
     * account (D10). Owned by this occurrence when {@link #fundMoveRecorded}.
     */
    @Column(name = "fund_move_transaction_id")
    private UUID fundMoveTransactionId;

    /** Whether the move back was recorded with the payment; false for the bank's, linked (N8). */
    @Column(name = "fund_move_recorded", nullable = false)
    private boolean fundMoveRecorded;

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
    protected BillOccurrence() {
        // Hibernate, and recordedFor().
    }

    /**
     * A row for a period somebody is about to record something against.
     *
     * @param dueDate and {@code expectedAmount}: what the projection said at this moment. Copied in
     *     deliberately — see the class Javadoc
     */
    public static BillOccurrence recordedFor(
            Bill bill, YearMonth period, LocalDate dueDate, Money expectedAmount) {
        Objects.requireNonNull(bill, "bill");
        BillOccurrence occurrence = new BillOccurrence();
        occurrence.householdId = bill.householdId();
        occurrence.billId = bill.id();
        occurrence.period = Objects.requireNonNull(period, "period").atDay(1);
        occurrence.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        occurrence.expectedAmount =
                Objects.requireNonNull(expectedAmount, "expectedAmount").amount();
        occurrence.status = OccurrenceStatus.DUE;
        return occurrence;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID billId() {
        return billId;
    }

    public YearMonth period() {
        return YearMonth.from(period);
    }

    public LocalDate dueDate() {
        return dueDate;
    }

    public BigDecimal expectedAmount() {
        return expectedAmount;
    }

    public OccurrenceStatus status() {
        return status;
    }

    public Optional<BigDecimal> actualAmount() {
        return Optional.ofNullable(actualAmount);
    }

    public Optional<LocalDate> paidDate() {
        return Optional.ofNullable(paidDate);
    }

    public Optional<UUID> transactionId() {
        return Optional.ofNullable(transactionId);
    }

    /** True only while the transaction it recorded is still linked. */
    public boolean recordedTransaction() {
        return recordedTransaction && transactionId != null;
    }

    public StatusSource statusSource() {
        return statusSource;
    }

    /** Whether an automatic mark held the debt's pay-down back for a hand payment (V95). */
    public boolean debtPaymentHeld() {
        return debtPaymentHeld;
    }

    /**
     * Says whether the mark that just marked this date held the debt's pay-down back for a payment
     * logged by hand (V95): an automatic mark, or Needs you's <i>Mark paid</i> (a {@code MANUAL}
     * mark, the review of 993b8a2f, N3). Only a date paid with a row can be held. Cleared when a
     * payment answering the date is logged, or the person answers that nothing is (N1).
     */
    public void debtPaymentHeld(boolean held) {
        this.debtPaymentHeld =
                held
                        && status == OccurrenceStatus.PAID
                        && (statusSource == StatusSource.AUTO_MATCHED
                                || statusSource == StatusSource.MANUAL)
                        && transactionId != null;
    }

    /** The card payment that auto-matched it paid, while the status is still that match. */
    public Optional<UUID> cardPaymentTransferGroupId() {
        return Optional.ofNullable(cardPaymentTransferGroupId);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    /**
     * Whether this is past its due date and still unsettled.
     *
     * <p><b>Derived, never stored.</b> Takes today as a parameter rather than reading a clock, so
     * that it is a pure function and the service decides what "today" means once.
     */
    public boolean isOverdue(LocalDate today) {
        return status == OccurrenceStatus.DUE && dueDate.isBefore(today);
    }

    /**
     * Records that it was paid.
     *
     * @param actual what was really paid — may differ from what was budgeted, and the difference is
     *     the useful number (ADR-0025)
     * @param transactionId the transaction that settled it, or null
     * @param recorded whether this payment wrote that transaction ("Paid from") rather than being
     *     linked to one that already existed
     */
    public void markPaid(
            Money actual,
            LocalDate paidOn,
            UUID transactionId,
            boolean recorded,
            StatusSource source,
            Currency baseCurrency) {
        Objects.requireNonNull(actual, "actualAmount");
        if (!actual.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "a bill is denominated in the household's base currency");
        }
        if (actual.isNegative()) {
            throw new IllegalArgumentException("a paid amount cannot be negative");
        }
        this.status = OccurrenceStatus.PAID;
        this.actualAmount = actual.amount();
        this.paidDate = Objects.requireNonNull(paidOn, "paidDate");
        if (recorded && transactionId == null) {
            throw new IllegalArgumentException("a recorded payment names its transaction");
        }
        this.transactionId = transactionId;
        this.recordedTransaction = recorded;
        this.statusSource = Objects.requireNonNull(source, "statusSource");
        // Any other way of marking it paid is not the card payment's.
        this.cardPaymentTransferGroupId = null;
        // Nor an earlier automatic mark's hold: a new mark says again (V95).
        this.debtPaymentHeld = false;
    }

    /**
     * Whether it is {@code PAID} with nothing behind it: no transaction, and not because a card
     * payment settled it (that payment is a transfer and is its record). Rows like this exist from
     * before "Mark paid" recorded or linked (#115); a transaction may be linked to one.
     */
    public boolean isPaidWithoutTransaction() {
        return status == OccurrenceStatus.PAID
                && transactionId == null
                && cardPaymentTransferGroupId == null;
    }

    /**
     * Follows the row that pays it after the row was edited in Transactions (#176): the paid amount
     * is the row's, and so is the paid date when it was the row's before. A date the person gave (a
     * "Paid, no transaction" filled later) stays theirs.
     */
    public void followRow(
            Money actual, LocalDate previousDate, LocalDate date, Currency baseCurrency) {
        if (status != OccurrenceStatus.PAID || transactionId == null) {
            throw new IllegalStateException("only a paid occurrence with a row follows it");
        }
        if (!actual.currency().equals(baseCurrency) || actual.isNegative()) {
            throw new IllegalArgumentException("a paid amount is positive, in the base currency");
        }
        this.actualAmount = actual.amount();
        if (fundCovered != null) {
            // A payment edited down never leaves the fund covering more than was paid (ADR-0093).
            this.fundCovered = fundCovered.min(actualAmount);
        }
        if (previousDate.equals(paidDate)) {
            this.paidDate = date;
        }
    }

    /**
     * Links a transaction to an occurrence that was already {@code PAID} with none (#115). It stays
     * paid, by whoever said so and when: the status, source and paid date are the person's
     * assertion and are kept; only the amount (now the transaction's own) and the link are filled
     * in. The occurrence does not own the transaction, so un-paying never deletes it.
     */
    public void fillTransaction(Money actual, UUID transactionId, Currency baseCurrency) {
        if (!isPaidWithoutTransaction()) {
            throw new IllegalStateException("only a paid occurrence with no transaction is filled");
        }
        Objects.requireNonNull(actual, "actualAmount");
        if (!actual.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "a bill is denominated in the household's base currency");
        }
        if (actual.isNegative()) {
            throw new IllegalArgumentException("a paid amount cannot be negative");
        }
        this.actualAmount = actual.amount();
        this.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        this.recordedTransaction = false;
    }

    /**
     * Undoes {@link #fillTransaction}: the link goes and the amount is put back at what it was paid
     * at, so the occurrence is "Paid, no transaction" again, as a person left it (ADR-0045: undo
     * removes only what it did). The status, source and paid date were never changed by the fill.
     */
    public void unfill(BigDecimal paidBefore) {
        if (status != OccurrenceStatus.PAID || transactionId == null || recordedTransaction) {
            throw new IllegalStateException("only a paid occurrence with a linked row is unfilled");
        }
        if (paidBefore == null || paidBefore.signum() < 0) {
            throw new IllegalArgumentException("a paid amount cannot be negative");
        }
        this.actualAmount = paidBefore;
        this.transactionId = null;
    }

    /**
     * A card payment paid this bill's debt: marked paid automatically, and remembered, so undoing
     * the card payment can return it to unpaid (and only while it is still this).
     */
    public void paidByCardPayment(
            Money actual, LocalDate paidOn, UUID transferGroupId, Currency baseCurrency) {
        markPaid(actual, paidOn, null, false, StatusSource.AUTO_MATCHED, baseCurrency);
        this.cardPaymentTransferGroupId =
                Objects.requireNonNull(transferGroupId, "transferGroupId");
    }

    /** A paid occurrence follows the row that paid it to the bank's date. */
    public void paidOnBankDate(LocalDate date) {
        if (paidDate != null) {
            this.paidDate = Objects.requireNonNull(date, "date");
        }
    }

    /**
     * The linked transaction was deleted. What a person recorded stands (the occurrence stays paid,
     * unlinked); what a charge rule inferred does not, so an {@code AUTO_MATCHED} payment returns
     * to unpaid with it (#112).
     */
    public void transactionRemoved() {
        if (statusSource == StatusSource.AUTO_MATCHED && status == OccurrenceStatus.PAID) {
            markDue();
            return;
        }
        this.transactionId = null;
        this.recordedTransaction = false;
    }

    /** What the fund paid of this payment, once stored at payment (ADR-0093). */
    public Optional<BigDecimal> fundCovered() {
        return Optional.ofNullable(fundCovered);
    }

    /** The move back's leg arriving in the paid-from account, while there is one. */
    public Optional<UUID> fundMoveTransactionId() {
        return Optional.ofNullable(fundMoveTransactionId);
    }

    /** Whether the move back was recorded by this payment (owned), not the bank's linked. */
    public boolean fundMoveRecorded() {
        return fundMoveRecorded && fundMoveTransactionId != null;
    }

    /**
     * Stores what the fund paid of this payment (D7): never negative, never more than was paid.
     *
     * @throws IllegalStateException unless paid
     */
    public void fundCovered(BigDecimal covered) {
        if (status != OccurrenceStatus.PAID) {
            throw new IllegalStateException("only a payment is covered by a fund");
        }
        if (covered == null) {
            this.fundCovered = null;
            return;
        }
        BigDecimal paid = actualAmount == null ? BigDecimal.ZERO : actualAmount;
        this.fundCovered = covered.max(BigDecimal.ZERO).min(paid);
    }

    /** The move back from savings, recorded with the payment or the bank's linked (D10, N8). */
    public void fundMovedBy(UUID arrivingLegId, boolean recorded) {
        if (status != OccurrenceStatus.PAID) {
            throw new IllegalStateException("only a payment moves money back from savings");
        }
        this.fundMoveTransactionId = Objects.requireNonNull(arrivingLegId, "arrivingLegId");
        this.fundMoveRecorded = recorded;
    }

    /** The move back's row was deleted or unlinked: Move is offered again. */
    public void fundMoveRemoved() {
        this.fundMoveTransactionId = null;
        this.fundMoveRecorded = false;
    }

    /** It did not apply this period. Not the same as unpaid. */
    public void markSkipped() {
        clearPaidFields();
        this.status = OccurrenceStatus.SKIPPED;
    }

    /** Back to unsettled — what the projection would have said. */
    public void markDue() {
        clearPaidFields();
        this.status = OccurrenceStatus.DUE;
    }

    /**
     * The paid fields belong to a PAID occurrence and to no other.
     *
     * <p>{@code ck_bill_occurrences_paid_fields} says the same thing. A DUE row carrying an actual
     * amount would make "what did we really pay this month" quietly wrong.
     */
    private void clearPaidFields() {
        this.actualAmount = null;
        this.paidDate = null;
        this.transactionId = null;
        this.recordedTransaction = false;
        this.statusSource = StatusSource.MANUAL;
        this.cardPaymentTransferGroupId = null;
        this.debtPaymentHeld = false;
        this.fundCovered = null;
        this.fundMoveTransactionId = null;
        this.fundMoveRecorded = false;
    }
}
