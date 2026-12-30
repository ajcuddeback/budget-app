package com.budgetowl.debt.domain;

import com.budgetowl.common.CurrencyMismatchException;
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
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A payment recorded against a debt — <b>a plan record, not a transaction</b> (ADR-0035).
 *
 * <p>Writing one moves no account balance and creates no ledger row <b>unless the person asked for
 * it</b>: with "Paid from" and the payment recorded (#88, ADR-0045, which amends ADR-0035) the same
 * save also writes the money-out transaction, flagged {@link #recordedTransaction()}. {@link
 * #transactionId()} names the real movement when there is one, and that link is <b>evidence, not
 * authority</b>: deleting the transaction clears the link and leaves the balance exactly where it
 * was.
 *
 * <p><b>The split is stored</b>, which looks like the opposite of the rule above it and is not.
 * {@link #interest()} and {@link #principal()} are what was true under the rate in force on {@link
 * #paidDate()}; recomputing a 2024 payment against today's APR would rewrite history to agree with
 * the present, which is the one thing an audit trail must not do.
 *
 * <p>{@code interest + principal = amount} and {@code balanceAfter = balance − principal} hold by
 * construction — see {@link #of} — so no payment ever loses or invents a cent.
 */
@Entity
@Table(name = "debt_payments")
public class DebtPayment implements HouseholdOwned {

    public static final int NOTE_MAX_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "debt_id", nullable = false, updatable = false)
    private UUID debtId;

    @Column(name = "paid_date", nullable = false)
    private LocalDate paidDate;

    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    @Column(name = "interest", nullable = false)
    private BigDecimal interest;

    @Column(name = "principal", nullable = false)
    private BigDecimal principal;

    @Column(name = "balance_after", nullable = false)
    private BigDecimal balanceAfter;

    @Enumerated(EnumType.STRING)
    @Column(name = "provenance", nullable = false)
    private PaymentProvenance provenance = PaymentProvenance.USER_LOGGED;

    /**
     * The charge whose linking to a bill logged this row (#112): an attach with {@code
     * recordDebtPayment}, or a check-in's ATTACH answer with one. Unlinking exactly that charge
     * removes the payment. Null for every other payment: one a check-in's MARK_PAID logged (there
     * is no charge), one a person logged, and every row written before it existed. Nulled by the
     * database when the charge is deleted.
     */
    @Column(name = "plan_link_transaction_id")
    private UUID planLinkTransactionId;

    @Column(name = "transaction_id")
    private UUID transactionId;

    /**
     * True when logging this payment also wrote the money-out transaction {@link #transactionId}
     * names (V56, #88): the two are one movement, and deleting the payment deletes it. False for a
     * transaction the payment was merely linked to.
     */
    @Column(name = "recorded_transaction", nullable = false)
    private boolean recordedTransaction;

    @Column(name = "bill_occurrence_id")
    private UUID billOccurrenceId;

    /**
     * True when logging this payment on the debt, with the row that moved the money, also marked
     * the debt's bill date paid (V93, #176): the occurrence is the payment's answer, not its
     * author. Undoing the payment returns the date to due; un-paying the bill leaves the payment
     * alone.
     */
    @Column(name = "marked_its_bill", nullable = false)
    private boolean markedItsBill;

    /**
     * The bill date a payment logged by hand pays, when the person said so (V94, #176): on Log a
     * payment, or "Yes, that was it" in Needs you. Null: the date is derived ({@code BillClaims}).
     */
    @Column(name = "claimed_due_date")
    private LocalDate claimedDueDate;

    /**
     * True when the bill date this payment pays was decided as it was logged (V100, ADR-0086
     * decision 14): {@link #claimedDueDate} is then the whole answer, empty meaning it claims none.
     * False on every payment from before, whose empty claim is undecided and asked about.
     */
    @Column(name = "claim_decided", nullable = false)
    private boolean claimDecided;

    /**
     * The person said this payment logged by hand is extra, on top of the regular one (V96, #176):
     * it claims no bill date and may claim none ({@code BillClaims}).
     */
    @Column(name = "extra_payment", nullable = false)
    private boolean extraPayment;

    /**
     * Which account the household says the money came from.
     *
     * <p><b>Not the account the debt is held at</b> ({@code Debt.accountId}): a card at Northbank
     * is paid from checking, and conflating the two would send slice 16's matching to the wrong
     * ledger. On its own it writes nothing to the account; with {@link #recordedTransaction} the
     * same save also wrote the spending there (#88, ADR-0045).
     */
    @Column(name = "paid_from_account_id")
    private UUID paidFromAccountId;

    @Column(name = "note")
    private String note;

    /** The planned extra this payment fulfils (ADR-0057), with {@link #plannedExtraPart}. */
    @Column(name = "planned_extra_id")
    private UUID plannedExtraId;

    /** How much of the payment counts toward {@link #plannedExtraId}: at most its amount. */
    @Column(name = "planned_extra_part")
    private BigDecimal plannedExtraPart;

    /**
     * The {@code transfer_group_id} of the card payment that logged this payment (V51, "Pay a
     * card"), or null for every payment a person or a check-in recorded. Set once, when it is
     * written; such a payment is changed only by undoing the card payment.
     */
    @Column(name = "card_payment_transfer_group_id", updatable = false)
    private UUID cardPaymentTransferGroupId;

    /**
     * A statement correction a bank loan link wrote (V87, rule 32b): at most one per debt per day,
     * and outside the payments a debt may hold. Set once, when it is written.
     */
    @Column(name = "from_bank", nullable = false, updatable = false)
    private boolean fromBank;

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
    protected DebtPayment() {
        // Hibernate, and of().
    }

    /**
     * The only way a payment row is built, so the two identities are arithmetic rather than
     * assertions a caller has to remember.
     *
     * @param balanceBefore what was owed before this payment — the figure the split is taken
     *     against
     * @param interest {@code round(balanceBefore × apr ÷ 100 ÷ 12, 4, HALF_EVEN)}. The principal
     *     takes the remainder, so the split reconciles exactly
     */
    public static DebtPayment of(
            Debt debt,
            LocalDate paidDate,
            Money amount,
            Money interest,
            Money balanceBefore,
            PaymentProvenance provenance) {
        Objects.requireNonNull(debt, "debt");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(interest, "interest");
        Objects.requireNonNull(balanceBefore, "balanceBefore");
        requireSameCurrency(debt.currency(), amount, interest, balanceBefore);

        DebtPayment payment = new DebtPayment();
        payment.householdId = debt.householdId();
        payment.debtId = debt.id();
        payment.paidDate = Objects.requireNonNull(paidDate, "paidDate");
        payment.provenance = Objects.requireNonNull(provenance, "provenance");
        payment.apply(amount, interest, balanceBefore);
        return payment;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID debtId() {
        return debtId;
    }

    public LocalDate paidDate() {
        return paidDate;
    }

    public BigDecimal amount() {
        return amount;
    }

    public BigDecimal interest() {
        return interest;
    }

    public BigDecimal principal() {
        return principal;
    }

    public BigDecimal balanceAfter() {
        return balanceAfter;
    }

    public Optional<UUID> planLinkTransactionId() {
        return Optional.ofNullable(planLinkTransactionId);
    }

    /**
     * This row is the payment that linking {@code charge} logged; see {@link
     * #planLinkTransactionId}.
     */
    public void loggedByLinking(UUID charge) {
        this.planLinkTransactionId = Objects.requireNonNull(charge, "charge");
    }

    public PaymentProvenance provenance() {
        return provenance;
    }

    public Optional<UUID> transactionId() {
        return Optional.ofNullable(transactionId);
    }

    public Optional<UUID> billOccurrenceId() {
        return Optional.ofNullable(billOccurrenceId);
    }

    public Optional<UUID> paidFromAccountId() {
        return Optional.ofNullable(paidFromAccountId);
    }

    public Optional<String> note() {
        return Optional.ofNullable(note);
    }

    public Optional<UUID> plannedExtraId() {
        return Optional.ofNullable(plannedExtraId);
    }

    public Optional<BigDecimal> plannedExtraPart() {
        return Optional.ofNullable(plannedExtraPart);
    }

    /** The card payment that logged this one, by its transfer's group id; empty for any other. */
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

    /** What was owed before this payment: the split's own opening balance, kept derivable. */
    public BigDecimal balanceBefore() {
        return balanceAfter.add(principal);
    }

    public void on(LocalDate newPaidDate) {
        this.paidDate = Objects.requireNonNull(newPaidDate, "paidDate");
    }

    /**
     * Corrects the amount, <b>keeping the interest that was true on the day</b>.
     *
     * <p>The principal takes the difference and the closing balance follows, so the split still
     * reconciles. Recomputing the interest here would silently rewrite history against today's
     * rate, which is exactly what storing the split exists to prevent — a household correcting a
     * mistyped figure is not telling us the rate was different.
     */
    public void correctAmount(Money corrected) {
        Objects.requireNonNull(corrected, "amount");
        Currency currency = corrected.currency();
        apply(corrected, Money.of(interest, currency), Money.of(balanceBefore(), currency));
    }

    /**
     * Makes the payment principal only, keeping its amount and the balance it was taken against.
     *
     * <p>For one case only: a correction moves this payment into a month whose interest another
     * payment already carries. Interest is charged once per debt per month (ADR-0043), and a
     * payment logged into that month would have been principal only, so a payment moved there is
     * too — otherwise the month would be charged twice.
     */
    public void carryNoInterest(Currency currency) {
        Objects.requireNonNull(currency, "currency");
        apply(
                Money.of(amount, currency),
                Money.zero(currency),
                Money.of(balanceBefore(), currency));
    }

    /** Links the payment to the real movement, or clears the link. Evidence, not authority. */
    public void settledBy(UUID newTransactionId) {
        this.transactionId = newTransactionId;
        this.recordedTransaction = false;
    }

    /**
     * Links the payment to the money-out transaction recorded in the same save: the payment owns
     * it, and deleting the payment deletes it (#88).
     */
    public void recordedWith(UUID newTransactionId) {
        this.transactionId = Objects.requireNonNull(newTransactionId, "transactionId");
        this.recordedTransaction = true;
    }

    /** Whether this payment wrote the transaction it names. */
    public boolean recordedTransaction() {
        return recordedTransaction && transactionId != null;
    }

    /**
     * Marks the payment as logged by the card payment whose transfer is {@code transferGroupId}.
     */
    public void loggedByCardPayment(UUID transferGroupId) {
        this.cardPaymentTransferGroupId =
                Objects.requireNonNull(transferGroupId, "transferGroupId");
    }

    /** Links the payment to the bill occurrence that wrote it, or clears the link. */
    public void recordedFrom(UUID newBillOccurrenceId) {
        this.billOccurrenceId = newBillOccurrenceId;
        this.markedItsBill = false;
    }

    /**
     * Links the payment to the bill occurrence its own row marked paid (#176, G8): the person's
     * payment, which answers the bill rather than being the bill's.
     */
    public void markedItsBill(UUID occurrenceId) {
        this.billOccurrenceId = Objects.requireNonNull(occurrenceId, "occurrenceId");
        this.markedItsBill = true;
    }

    /**
     * The bill date this payment pays, decided (V94, V100): as it is logged, or by the person since
     * ("Yes, that was it"); null for none. Never read again from the payment's date or what other
     * payments reached since.
     */
    public void claims(LocalDate dueDate) {
        this.claimedDueDate = dueDate;
        this.claimDecided = true;
    }

    /**
     * Takes a claim back: the payment's bill date is undecided again, as a payment from before V100
     * is, and a bank row it may be is asked about.
     */
    public void unclaim() {
        this.claimedDueDate = null;
        this.claimDecided = false;
    }

    /**
     * Whether the bill date this payment pays was decided (V100), as it was logged or by the person
     * since: false for a payment from before, whose empty claim is undecided.
     */
    public boolean claimDecided() {
        return claimDecided;
    }

    public Optional<LocalDate> claimedDueDate() {
        return Optional.ofNullable(claimedDueDate);
    }

    /** The person says this payment is extra: it pays no bill date (V96). */
    public void markExtra() {
        this.extraPayment = true;
    }

    /** Whether the person said this payment is extra (V96). */
    public boolean isExtraPayment() {
        return extraPayment;
    }

    /** Whether this payment marked its bill's date paid when it was logged (V93). */
    public boolean markedItsBill() {
        return markedItsBill && billOccurrenceId != null;
    }

    /**
     * Records which account the money came from, or clears it.
     *
     * <p>The id must already have been resolved through this household — the column's composite
     * foreign key refuses another household's account, but a {@code 404} read better than a
     * constraint violation.
     */
    public void paidFrom(UUID newPaidFromAccountId) {
        this.paidFromAccountId = newPaidFromAccountId;
    }

    /**
     * Says which planned extra this payment fulfils and how much of it, or clears both with nulls.
     *
     * <p>Whether the link is allowed is the service's decision, taken under the planned extra's
     * lock; the table's checks are the backstop for the part being positive and at most the amount.
     */
    public void fulfils(UUID newPlannedExtraId, Money part) {
        if ((newPlannedExtraId == null) != (part == null)) {
            throw new IllegalArgumentException(
                    "a planned extra link has an id and a part, or neither");
        }
        this.plannedExtraId = newPlannedExtraId;
        this.plannedExtraPart = part == null ? null : part.amount();
    }

    /** Marks a new statement correction as the bank's (rule 32b). */
    public DebtPayment fromTheBank() {
        if (provenance != PaymentProvenance.STATEMENT_CORRECTION || id != null) {
            throw new IllegalStateException("only a new statement correction comes from a bank");
        }
        this.fromBank = true;
        return this;
    }

    public boolean fromBank() {
        return fromBank;
    }

    /** A blank note is cleared rather than stored: {@code ck_debt_payments_note} refuses one. */
    public void annotate(String newNote) {
        if (newNote == null || newNote.isBlank()) {
            this.note = null;
            return;
        }
        String trimmed = newNote.strip();
        if (trimmed.length() > NOTE_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "a note is at most " + NOTE_MAX_LENGTH + " characters");
        }
        this.note = trimmed;
    }

    private void apply(Money paid, Money interestThen, Money balanceBefore) {
        Money principalPart = paid.minus(interestThen);
        this.amount = paid.amount();
        this.interest = interestThen.amount();
        this.principal = principalPart.amount();
        this.balanceAfter = balanceBefore.minus(principalPart).amount();
    }

    private static void requireSameCurrency(Currency expected, Money... amounts) {
        for (Money amount : amounts) {
            if (!amount.currency().equals(expected)) {
                throw new CurrencyMismatchException(expected, amount.currency());
            }
        }
    }

    /**
     * Ids, a date and how it got here. <b>Never an amount</b>: a payment history is a behavioural
     * record — who pays late, who pays extra, and when money appeared.
     */
    @Override
    public String toString() {
        return "DebtPayment[id="
                + id
                + ", debtId="
                + debtId
                + ", paidDate="
                + paidDate
                + ", provenance="
                + provenance
                + "]";
    }
}
