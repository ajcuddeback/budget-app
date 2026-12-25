package com.budgetowl.bank.domain;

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
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One loan at the bank tracked as one debt (V87, rule 32b, ADR-0078). It syncs no rows: each sync
 * records what the bank says is owed as the debt's balance for the bank's day.
 */
@Entity
@Table(name = "bank_loan_links")
public class BankLoanLink implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "connection_id", nullable = false, updatable = false)
    private UUID connectionId;

    @Column(name = "debt_id", nullable = false, updatable = false)
    private UUID debtId;

    @Column(name = "provider_account_hash", nullable = false, updatable = false)
    private String providerAccountHash;

    @Column(name = "bank_name", nullable = false)
    private String bankName;

    @Column(name = "account_name", nullable = false)
    private String accountName;

    /** {@code NUMERIC(19,4)}, what is owed, never negative, in the debt's currency. */
    @Column(name = "bank_balance")
    private BigDecimal bankBalance;

    @Column(name = "balance_at")
    private Instant balanceAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "flag")
    private LoanLinkFlag flag;

    @Column(name = "created_debt", nullable = false, updatable = false)
    private boolean createdDebt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BankLoanLink() {
        // Hibernate.
    }

    public static BankLoanLink of(
            UUID householdId,
            UUID connectionId,
            UUID debtId,
            String providerAccountHash,
            String bankName,
            String accountName,
            boolean createdDebt) {
        BankLoanLink link = new BankLoanLink();
        link.householdId = Objects.requireNonNull(householdId, "householdId");
        link.connectionId = Objects.requireNonNull(connectionId, "connectionId");
        link.debtId = Objects.requireNonNull(debtId, "debtId");
        link.providerAccountHash = Objects.requireNonNull(providerAccountHash, "hash");
        link.bankName = Objects.requireNonNull(bankName, "bankName");
        link.accountName = Objects.requireNonNull(accountName, "accountName");
        link.createdDebt = createdDebt;
        return link;
    }

    /** What the bank said is owed, and when; clears the last sync's flag. */
    public void bankSays(Money owed, Instant asOf) {
        if (owed.isNegative()) {
            throw new IllegalArgumentException("what is owed is never negative");
        }
        this.bankBalance = owed.amount();
        this.balanceAt = Objects.requireNonNull(asOf, "asOf");
        this.flag = null;
    }

    public void flagged(LoanLinkFlag as) {
        this.flag = Objects.requireNonNull(as, "flag");
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID connectionId() {
        return connectionId;
    }

    public UUID debtId() {
        return debtId;
    }

    public String providerAccountHash() {
        return providerAccountHash;
    }

    public String bankName() {
        return bankName;
    }

    public String accountName() {
        return accountName;
    }

    public Optional<Money> bankBalance(Currency currency) {
        return Optional.ofNullable(bankBalance).map(amount -> Money.of(amount, currency));
    }

    public Instant balanceAt() {
        return balanceAt;
    }

    public Optional<LoanLinkFlag> flag() {
        return Optional.ofNullable(flag);
    }

    public boolean createdDebt() {
        return createdDebt;
    }

    @Override
    public String toString() {
        return "BankLoanLink[id=" + id + "]";
    }
}
