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
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** One bank account linked to one Nightjar Budget account (rule 7). */
@Entity
@Table(name = "bank_account_links")
public class BankAccountLink implements HouseholdOwned {

    /**
     * The order accounts are locked in everywhere: {@link UUID}'s own, which the services sort by.
     * The database orders uuids as unsigned bytes, which differs, so it is never asked to.
     */
    public static final Comparator<BankAccountLink> LOCK_ORDER =
            Comparator.comparing(BankAccountLink::accountId);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "connection_id", nullable = false, updatable = false)
    private UUID connectionId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "provider_account_hash", nullable = false, updatable = false)
    private String providerAccountHash;

    @Column(name = "bank_name", nullable = false)
    private String bankName;

    @Column(name = "account_name", nullable = false)
    private String accountName;

    @Column(name = "sync_from", nullable = false)
    private LocalDate syncFrom;

    @Column(name = "cutoff_at", updatable = false)
    private Instant cutoffAt;

    @Column(name = "created_account", nullable = false, updatable = false)
    private boolean createdAccount;

    @Column(name = "watermark")
    private Instant watermark;

    @Enumerated(EnumType.STRING)
    @Column(name = "flag")
    private LinkFlag flag;

    /** {@code NUMERIC(19,4)}, in the linked account's currency. */
    @Column(name = "bank_balance")
    private BigDecimal bankBalance;

    @Column(name = "balance_at")
    private Instant balanceAt;

    /** Rows the last sync returned dated before the sync-from (rule 8): a count only. */
    @Column(name = "left_out_rows", nullable = false)
    private int leftOutRows;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BankAccountLink() {
        // Hibernate.
    }

    /**
     * @param cutoffAt for an account opened with a bank balance, the instant of that balance;
     *     otherwise null
     * @param createdAccount true when this link is the one that created the account
     */
    public static BankAccountLink of(
            UUID householdId,
            UUID connectionId,
            UUID accountId,
            String providerAccountHash,
            String bankName,
            String accountName,
            LocalDate syncFrom,
            Instant cutoffAt,
            boolean createdAccount) {
        BankAccountLink link = new BankAccountLink();
        link.householdId = Objects.requireNonNull(householdId, "householdId");
        link.connectionId = Objects.requireNonNull(connectionId, "connectionId");
        link.accountId = Objects.requireNonNull(accountId, "accountId");
        link.providerAccountHash = Objects.requireNonNull(providerAccountHash, "hash");
        link.bankName = bankName;
        link.accountName = accountName;
        link.syncFrom = Objects.requireNonNull(syncFrom, "syncFrom");
        link.cutoffAt = cutoffAt;
        link.createdAccount = createdAccount;
        return link;
    }

    /** Moving it earlier starts again from there (rule 17). */
    public void syncFrom(LocalDate date) {
        if (date.isBefore(syncFrom)) {
            this.watermark = null;
            // The next sync brings them in, or counts again what is still before the new date.
            this.leftOutRows = 0;
        }
        this.syncFrom = date;
    }

    public void named(String bank, String name) {
        this.bankName = bank;
        this.accountName = name;
    }

    public void bankSays(Money balance, Instant asOf) {
        this.bankBalance = balance.amount();
        this.balanceAt = asOf;
    }

    /** A figure in one currency must never be shown under another. */
    public void forgetBankBalance() {
        this.bankBalance = null;
        this.balanceAt = null;
    }

    public void fullySynced(Instant through) {
        if (watermark == null || through.isAfter(watermark)) {
            this.watermark = through;
        }
        this.flag = null;
    }

    /** What the last full sync left out because of the sync-from date (rule 8). */
    public void leftOut(int rows) {
        if (rows < 0) {
            throw new IllegalArgumentException("rows");
        }
        this.leftOutRows = rows;
    }

    public int leftOutRows() {
        return leftOutRows;
    }

    public void succeededWithoutDate() {
        this.flag = null;
    }

    public void flagged(LinkFlag as) {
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

    public UUID accountId() {
        return accountId;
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

    public LocalDate syncFrom() {
        return syncFrom;
    }

    public Optional<Instant> cutoffAt() {
        return Optional.ofNullable(cutoffAt);
    }

    public boolean createdAccount() {
        return createdAccount;
    }

    public Optional<Instant> watermark() {
        return Optional.ofNullable(watermark);
    }

    public Optional<LinkFlag> flag() {
        return Optional.ofNullable(flag);
    }

    public Optional<Money> bankBalance(Currency currency) {
        return Optional.ofNullable(bankBalance).map(amount -> Money.of(amount, currency));
    }

    public Instant balanceAt() {
        return balanceAt;
    }

    @Override
    public String toString() {
        return "BankAccountLink[id=" + id + "]";
    }
}
