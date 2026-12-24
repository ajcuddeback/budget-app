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
 * One bank account tracked as one investment asset (V75, rule 32a). It syncs no rows: each sync
 * records the bank's balance as the investment's value and its holdings as positions.
 */
@Entity
@Table(name = "bank_investment_links")
public class BankInvestmentLink implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "connection_id", nullable = false, updatable = false)
    private UUID connectionId;

    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    @Column(name = "provider_account_hash", nullable = false, updatable = false)
    private String providerAccountHash;

    @Column(name = "bank_name", nullable = false)
    private String bankName;

    @Column(name = "account_name", nullable = false)
    private String accountName;

    /** {@code NUMERIC(19,4)}, in the investment's currency. */
    @Column(name = "bank_value")
    private BigDecimal bankValue;

    @Column(name = "value_at")
    private Instant valueAt;

    @Column(name = "holdings_read", nullable = false)
    private int holdingsRead;

    @Column(name = "holdings_skipped", nullable = false)
    private int holdingsSkipped;

    @Enumerated(EnumType.STRING)
    @Column(name = "flag")
    private InvestmentLinkFlag flag;

    @Column(name = "created_asset", nullable = false, updatable = false)
    private boolean createdAsset;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BankInvestmentLink() {
        // Hibernate.
    }

    public static BankInvestmentLink of(
            UUID householdId,
            UUID connectionId,
            UUID assetId,
            String providerAccountHash,
            String bankName,
            String accountName,
            boolean createdAsset) {
        BankInvestmentLink link = new BankInvestmentLink();
        link.householdId = Objects.requireNonNull(householdId, "householdId");
        link.connectionId = Objects.requireNonNull(connectionId, "connectionId");
        link.assetId = Objects.requireNonNull(assetId, "assetId");
        link.providerAccountHash = Objects.requireNonNull(providerAccountHash, "hash");
        link.bankName = bankName;
        link.accountName = accountName;
        link.createdAsset = createdAsset;
        return link;
    }

    /** What the last sync recorded. */
    public void bankSays(Money value, Instant asOf, int read, int skipped) {
        this.bankValue = value.amount();
        this.valueAt = Objects.requireNonNull(asOf, "asOf");
        this.holdingsRead = Math.clamp(read, 0, 1000);
        this.holdingsSkipped = Math.clamp(skipped, 0, 1000);
        this.flag = null;
    }

    /**
     * Holdings only, when the bank gave no usable balance. Clears the last sync's flag: a caller
     * that has a reason for this one (a balance below zero, nothing recorded) flags it after.
     */
    public void holdingsSeen(int read, int skipped) {
        this.holdingsRead = Math.clamp(read, 0, 1000);
        this.holdingsSkipped = Math.clamp(skipped, 0, 1000);
        this.flag = null;
    }

    public void flagged(InvestmentLinkFlag as) {
        this.flag = as;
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

    public UUID assetId() {
        return assetId;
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

    public Optional<Money> bankValue(Currency currency) {
        return Optional.ofNullable(bankValue).map(amount -> Money.of(amount, currency));
    }

    public Instant valueAt() {
        return valueAt;
    }

    public int holdingsRead() {
        return holdingsRead;
    }

    public int holdingsSkipped() {
        return holdingsSkipped;
    }

    public Optional<InvestmentLinkFlag> flag() {
        return Optional.ofNullable(flag);
    }

    public boolean createdAsset() {
        return createdAsset;
    }

    @Override
    public String toString() {
        return "BankInvestmentLink[id=" + id + "]";
    }
}
