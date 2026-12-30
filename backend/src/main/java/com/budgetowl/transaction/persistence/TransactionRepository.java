package com.budgetowl.transaction.persistence;

import com.budgetowl.investmove.persistence.MovedRows;
import com.budgetowl.tag.persistence.TransactionTagRepository;
import com.budgetowl.transaction.domain.Transaction;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Transactions — the repository the rest of the product reads money through.
 *
 * <p><b>Every method takes a {@code householdId}</b>, or takes the entity itself. See {@code
 * AccountRepository} for the full reasoning; {@code
 * ArchitectureTest.household_owned_data_is_unreachable_without_its_household} fails the build if an
 * unscoped lookup is added, and inspects the query text as well as the signature.
 *
 * <p><b>Filters are nullable bound parameters, not assembled SQL.</b> The ledger takes an account,
 * a category, a date range and a free-text search; each one is applied by an {@code (:param is null
 * or ...)} clause so there is a single query with a single plan rather than a string built from
 * caller input. An {@code ORDER BY} is never taken from a parameter
 * (docs/guides/database-style.md).
 *
 * <p>Sorting is {@code date DESC, id DESC} throughout, matching {@code
 * ix_transactions_household_date}: the tiebreak on {@code id} is what stops paging repeating or
 * skipping a row when several transactions share a date, which for a ledger is the normal case.
 *
 * <p><b>Why "no filter" is a match-all VALUE for the text and date filters, and a null only for the
 * ids.</b> Hibernate renders every occurrence of a named parameter as its own placeholder, so
 * {@code (:from is null or t.date >= :from)} becomes {@code (? is null or date >= ?)} — two binds.
 * A bind that appears only inside {@code IS NULL} has no context to take a type from, and whether
 * that is fatal depends on the driver: pgjdbc sends a UUID with its type OID, so {@code ? is null}
 * resolves, but it sends a {@code LocalDate} unspecified, and PostgreSQL answers <em>could not
 * determine data type of parameter $6</em> and the ledger returns 500. A {@code like} pattern fails
 * the same way, and lowercasing in SQL fails even earlier with {@code lower(bytea) does not exist}.
 * An HQL {@code cast(:from as LocalDate)} is no help either: the Java type already matches, so
 * Hibernate emits no SQL cast to carry the type.
 *
 * <p>So the date bounds and the search pattern are always real values — {@code
 * LedgerFilter.EARLIEST} / {@code LATEST} and {@code "%"} — and mean "everything" by matching
 * everything. The id filters keep {@code (:id is null or ...)} because their binds are typed and
 * the null reads more clearly than a sentinel UUID, which does not exist. All of it was found by
 * the ledger tests, which is why they exercise each filter separately rather than only the
 * unfiltered list.
 */
public interface TransactionRepository extends Repository<Transaction, UUID> {

    Transaction save(Transaction transaction);

    /** See {@code AccountRepository.saveAndFlush} — {@code @Version} is bumped at flush. */
    Transaction saveAndFlush(Transaction transaction);

    /**
     * Hard-deletes a transaction.
     *
     * <p>A real delete rather than a tombstone: a household that mistypes an amount needs the wrong
     * figure gone, not struck through for ever. "Append-mostly" in {@code docs/domain/model.md}
     * describes corrections keeping an audit trail, which is what {@code created_at} / {@code
     * updated_at} and the version counter are for — not a graveyard of deleted rows that every
     * later sum has to remember to exclude.
     */
    void delete(Transaction transaction);

    Optional<Transaction> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * The transfer group this row is in, read from the database rather than from a row already
     * loaded: for a caller that looked, then locked, and must know nothing changed between (#149).
     * Empty for a row in no transfer, and for a row that is not this household's.
     */
    @Query(
            """
            select t.transferGroupId from Transaction t
            where t.id = :id and t.householdId = :householdId
            """)
    Optional<UUID> findTransferGroupIdOf(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /**
     * The rows that look like one about to be saved (#115): same account, same amount (numeric
     * equality, so {@code 65.00} is {@code 65.0000}), dated within the window, and the same payee,
     * leaving out {@code excludeId} (an id that matches nothing for "none": a null cannot be bound
     * here). The whole window is read, up to the page's safety bound; the caller orders and caps.
     */
    @Query(
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
              and t.amount = :amount
              and t.date >= :from and t.date <= :to
              and t.payeeId = :payeeId
              and t.balanceCorrection = false
              and t.id <> :excludeId
            order by t.date desc, t.id asc
            """)
    List<Transaction> likelyDuplicatesWithPayee(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("amount") java.math.BigDecimal amount,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("payeeId") UUID payeeId,
            @Param("excludeId") UUID excludeId,
            Pageable page);

    /** {@link #likelyDuplicatesWithPayee} for a row with no payee: both having none is a match. */
    @Query(
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
              and t.amount = :amount
              and t.date >= :from and t.date <= :to
              and t.payeeId is null
              and t.balanceCorrection = false
              and t.id <> :excludeId
            order by t.date desc, t.id asc
            """)
    List<Transaction> likelyDuplicatesWithoutPayee(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("amount") java.math.BigDecimal amount,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("excludeId") UUID excludeId,
            Pageable page);

    /** These rows of one household; an id that is not its own is simply absent. */
    List<Transaction> findAllByHouseholdIdAndIdIn(UUID householdId, Collection<UUID> ids);

    /**
     * The same row, locked {@code FOR UPDATE} until the transaction ends.
     *
     * <p>For decisions that read one thing and write another, where the version check cannot help:
     * filing a row in an envelope inserts an entry and never touches the row, and pairing two rows
     * into a transfer updates them without looking at entries. Both take this lock first, so
     * whichever commits second sees the first (slice-12 security re-audit: "a transfer is not
     * spending" must hold under concurrency, not only one request at a time).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            """
            select t from Transaction t
            where t.id = :id and t.householdId = :householdId
            """)
    Optional<Transaction> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /**
     * The ledger's filters, shared by the page, its count and the tag total so the three cannot
     * disagree about which rows are in it.
     *
     * <p>Category filters read {@code TransactionCategoryLine} (#96), so a split row is found by
     * any of its lines' categories, and is in "Needs a category" when one of its lines has none.
     *
     * <p>The source filter (0.9.0) is two typed flags rather than one nullable enum, for the reason
     * in the class note: a null bind that appears only beside {@code IS NULL} has no type. A row is
     * the bank's when its {@code external_id} carries the bank scheme, the same test as the view's
     * {@code synced}.
     */
    String LEDGER_WHERE =
            """
            where t.householdId = :householdId
              and (:accountId is null or t.accountId = :accountId)
              and (:categoryId is null
                   or exists (select 1 from TransactionCategoryLine l
                              where l.householdId = :householdId and l.transactionId = t.id
                                and l.categoryId = :categoryId))
              and (:uncategorisedOnly = false
                   or (t.transferGroupId is null and t.balanceCorrection = false
                       and"""
                    + MovedRows.NOT_MOVED
                    + """
                       and not exists (select 1 from BankRowAnswer o
                                       where o.householdId = :householdId
                                         and o.transactionId = t.id
                                         and o.answer = com.budgetowl.bankpair.domain.BankRowAnswer.Kind.OUTSIDE)
                       and exists (select 1 from TransactionCategoryLine l
                                   where l.householdId = :householdId and l.transactionId = t.id
                                     and l.categoryId is null)))
              and """
                    + TransactionTagRepository.TAGGED
                    + """
              and t.date >= :from
              and t.date <= :to
              and (:newFromBankOnly = false
                   or exists (select 1 from SyncedRowMark s
                              where s.householdId = :householdId and s.transactionId = t.id
                                and s.written = true and s.createdAt > :newSince))
              and (lower(coalesce(t.note, '')) like :search escape '\\'
                   or t.payeeId in (
                       select p.id from Payee p
                       where p.householdId = :householdId
                         and lower(p.name) like :search escape '\\'))
            """
                    + " and (:bankOnly = false or t.externalId like '"
                    + Transaction.BANK_ID_PREFIX
                    + "%')"
                    + " and (:handOnly = false or t.externalId is null"
                    + " or t.externalId not like '"
                    + Transaction.BANK_ID_PREFIX
                    + "%')"
                    + " and (:payeeId is null or t.payeeId = :payeeId) ";

    /**
     * The ledger: one household's transactions, newest first, narrowed by whichever filters the
     * caller supplied.
     *
     * @param accountId null for every account
     * @param categoryId null for every category. A null cannot express "uncategorised only",
     *     because it already means "do not filter" — hence the separate flag below
     * @param uncategorisedOnly true for the work queue: transactions with no category (or a split
     *     line with none), excluding transfers and card payments marked as paid from an account the
     *     household does not track (ADR-0082). It composes with every other filter here, so "what
     *     still needs a category on the current account" is one query and one answer
     * @param tagId null for every row; otherwise only the rows carrying this tag, which the caller
     *     has already checked is the household's
     * @param from the inclusive lower bound, and <b>never null</b> — "no lower bound" is {@code
     *     LedgerFilter.EARLIEST}. See the class note on why.
     * @param to the inclusive upper bound, never null — "no upper bound" is {@code
     *     LedgerFilter.LATEST}
     * @param search null for no text search; otherwise an already-lowercased, already-escaped
     *     {@code like} pattern. <b>The lowercasing happens in Java, not in SQL.</b> {@code
     *     lower(:search)} would read better, but this parameter is nullable and Hibernate cannot
     *     infer a type for a null bind — PostgreSQL then sees {@code lower(bytea)} and the whole
     *     ledger is a 500. Only the COLUMN is lowered here; {@code TransactionService.likePattern}
     *     lowers the pattern to match.
     * @param bankOnly true for only the rows a bank sync wrote or adopted (0.9.0)
     * @param handOnly true for only the rows it did not; never true with {@code bankOnly}
     * @param payeeId null for every payee; otherwise only this payee's rows, which the caller has
     *     already checked is the household's (0.9.0)
     */
    @Query(
            value =
                    "select t from Transaction t "
                            + LEDGER_WHERE
                            + " order by t.date desc, t.id desc",
            countQuery = "select count(t) from Transaction t " + LEDGER_WHERE)
    Page<Transaction> findLedger(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("categoryId") UUID categoryId,
            @Param("uncategorisedOnly") boolean uncategorisedOnly,
            @Param("tagId") UUID tagId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("search") String search,
            @Param("bankOnly") boolean bankOnly,
            @Param("handOnly") boolean handOnly,
            @Param("payeeId") UUID payeeId,
            @Param("newFromBankOnly") boolean newFromBankOnly,
            @Param("newSince") Instant newSince,
            Pageable pageable);

    /**
     * Every row {@link #findLedger} would return, on any page, summed per currency (#96): the total
     * for a tag. The account carries its own household predicate, as in the reports.
     */
    @Query(
            "select new com.budgetowl.transaction.persistence.CurrencyTotal(a.currency, sum(t.amount))"
                    + " from Transaction t join Account a on a.id = t.accountId"
                    + " and a.householdId = :householdId "
                    + LEDGER_WHERE
                    + " group by a.currency")
    List<CurrencyTotal> ledgerTotals(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("categoryId") UUID categoryId,
            @Param("uncategorisedOnly") boolean uncategorisedOnly,
            @Param("tagId") UUID tagId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("search") String search,
            @Param("bankOnly") boolean bankOnly,
            @Param("handOnly") boolean handOnly,
            @Param("payeeId") UUID payeeId,
            @Param("newFromBankOnly") boolean newFromBankOnly,
            @Param("newSince") Instant newSince);

    /**
     * Every row {@link #findLedger} would return dated on one of {@code days}, on any page, summed
     * per day and currency (0.9.0): each day header's total. The caller passes the days of the page
     * it is showing, at most a page's worth, so the query is bounded by the page and not by the
     * ledger. The account carries its own household predicate, as in {@link #ledgerTotals}.
     */
    @Query(
            "select new com.budgetowl.transaction.persistence.DayCurrencyTotal("
                    + "t.date, a.currency, sum(t.amount))"
                    + " from Transaction t join Account a on a.id = t.accountId"
                    + " and a.householdId = :householdId "
                    + LEDGER_WHERE
                    + " and t.date in :days"
                    + " group by t.date, a.currency")
    List<DayCurrencyTotal> ledgerDayTotals(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("categoryId") UUID categoryId,
            @Param("uncategorisedOnly") boolean uncategorisedOnly,
            @Param("tagId") UUID tagId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("search") String search,
            @Param("bankOnly") boolean bankOnly,
            @Param("handOnly") boolean handOnly,
            @Param("payeeId") UUID payeeId,
            @Param("newFromBankOnly") boolean newFromBankOnly,
            @Param("newSince") Instant newSince,
            @Param("days") Collection<LocalDate> days);

    /**
     * How many rows {@link #findLedger} would return over every page: its own count query, for a
     * caller that wants only the number ("Needs you"'s summary, 0.9.0).
     */
    @Query("select count(t) from Transaction t " + LEDGER_WHERE)
    long countLedger(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("categoryId") UUID categoryId,
            @Param("uncategorisedOnly") boolean uncategorisedOnly,
            @Param("tagId") UUID tagId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("search") String search,
            @Param("bankOnly") boolean bankOnly,
            @Param("handOnly") boolean handOnly,
            @Param("payeeId") UUID payeeId,
            @Param("newFromBankOnly") boolean newFromBankOnly,
            @Param("newSince") Instant newSince);

    /**
     * The posted total per account, with each account's currency alongside it.
     *
     * <p>The currency comes from the join because a transaction does not carry one — it is
     * denominated by its account (see {@code V12}) — and the caller needs a {@code Money}, which
     * cannot exist without it. Grouping by the currency as well as the account is free: an account
     * has exactly one.
     *
     * <p><b>Batched by design.</b> The accounts list asks about every row at once; asking per
     * account would be an N+1 on the hot path of the main screen.
     */
    /**
     * The ledger figures a card in the debt plan is read from, for several cards in one query. A
     * payment is a transfer leg arriving; interest is a row logged as {@code INTEREST}.
     */
    @Query(
            """
            select new com.budgetowl.transaction.persistence.CardLedger(
                       t.accountId,
                       sum(t.amount),
                       sum(case when t.amount > 0 and t.transferGroupId is not null
                                then 1 else 0 end),
                       max(case when t.amount > 0 and t.transferGroupId is not null
                                then t.date end),
                       sum(case when t.amount > 0 and t.transferGroupId is not null
                                     and t.date between :from and :to
                                then t.amount end),
                       sum(case when t.cardCharge = com.budgetowl.transaction.domain.CardCharge.INTEREST
                                     and t.date between :from and :to
                                then 1 else 0 end))
            from Transaction t
            where t.householdId = :householdId
              and t.accountId in :accountIds
            group by t.accountId
            """)
    List<CardLedger> cardLedgers(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query(
            """
            select new com.budgetowl.transaction.persistence.AccountTotal(
                       t.accountId, a.currency, sum(t.amount))
            from Transaction t, Account a
            where a.id = t.accountId
              and a.householdId = :householdId
              and t.householdId = :householdId
              and t.accountId in :accountIds
            group by t.accountId, a.currency
            """)
    List<AccountTotal> totalsByAccount(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds);

    /**
     * What the account's rows dated on or before {@code asOf} sum to, every row counting whatever
     * its status, exactly as {@link #totalsByAccount} does: Correct balance reconciles against the
     * same balance the account shows (#133). A balance correction counts here, which is the point
     * of it. Zero for an account with no such row.
     */
    @Query(
            """
            select coalesce(sum(t.amount), 0) from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
              and t.date <= :asOf
            """)
    java.math.BigDecimal sumUpTo(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("asOf") LocalDate asOf);

    /**
     * Whether the account has a row dated after {@code asOf}: it still counts in today's balance.
     */
    @Query(
            """
            select count(t) > 0 from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
              and t.date > :asOf
            """)
    boolean existsAfter(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("asOf") LocalDate asOf);

    /**
     * Every account's transactions summed by the day they are dated, oldest first: one query for
     * the whole household, however many years it holds. The net worth history rolls each balance
     * forward from these, so no day needs a query of its own.
     */
    @Query(
            """
            select new com.budgetowl.transaction.persistence.AccountDayTotal(
                       t.accountId, t.date, sum(t.amount))
            from Transaction t
            where t.householdId = :householdId
            group by t.accountId, t.date
            order by t.accountId asc, t.date asc
            """)
    List<AccountDayTotal> dayTotals(@Param("householdId") UUID householdId);

    /**
     * Which of these accounts have any transaction at all.
     *
     * <p>Deliberately not derived from {@link #totalsByAccount}: a total of zero is not the same
     * fact as no transactions, and an account with +50 and -50 has history whose currency must not
     * be reinterpreted and whose rows must not be deleted.
     */
    @Query(
            """
            select distinct t.accountId from Transaction t
            where t.householdId = :householdId
              and t.accountId in :accountIds
            """)
    List<UUID> accountIdsWithHistory(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds);

    /**
     * The newest row's date per account, whatever its status: a balance correction is a row, so it
     * counts (redesign API gap 3, *"By hand · Aug 9"*). One grouped read for the whole list.
     *
     * <p>Rows dated after {@code through} (today) are left out: a post-dated row is not activity
     * yet, and would otherwise read as *"By hand · Dec 31"* in August.
     */
    @Query(
            """
            select new com.budgetowl.transaction.persistence.AccountLastActivity(
                       t.accountId, max(t.date))
            from Transaction t
            where t.householdId = :householdId
              and t.accountId in :accountIds
              and t.date <= :through
            group by t.accountId
            """)
    List<AccountLastActivity> lastActivityByAccount(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds,
            @Param("through") LocalDate through);

    /**
     * Whether this one account has any transaction. Used by the delete and re-denominate guards.
     */
    @Query(
            """
            select count(t) > 0 from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
            """)
    boolean existsForAccount(
            @Param("householdId") UUID householdId, @Param("accountId") UUID accountId);

    /** For the empty state, which on first run is the common case rather than an error. */
    /**
     * Both legs of one transfer, <b>the leaving one first</b>.
     *
     * <p>Ordered by amount ascending, and {@code TransferService} depends on it: the trigger
     * guarantees one negative leg and one positive one, so the negative is always first — in a
     * cross-currency pair too, where the magnitudes differ. The ordering is a literal in the query
     * and not a parameter, so no caller can change what {@code legs.get(0)} means.
     *
     * <p>Scoped on the household as every method here is. The group id comes from a path, so it is
     * a lookup key and never evidence of ownership — another household's group returns nothing and
     * the service turns that into a {@code 404}.
     *
     * <p>Returns a {@code List} rather than a pair type on purpose: a group with anything other
     * than two rows is exactly what {@code trg_transactions_transfer_pair} exists to prevent, and a
     * service that received a pair type could not notice that it had happened anyway.
     */
    @Query(
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.transferGroupId = :transferGroupId
            order by t.amount asc, t.id asc
            """)
    List<Transaction> findTransferLegs(
            @Param("householdId") UUID householdId, @Param("transferGroupId") UUID transferGroupId);

    /** The arriving leg of every transfer in a lump sum, one per card. */
    @Query(
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.cardPaymentGroupId = :groupId
              and t.amount > 0
            """)
    List<Transaction> findCardPaymentGroupLegs(
            @Param("householdId") UUID householdId, @Param("groupId") UUID groupId);

    long countByHouseholdId(UUID householdId);

    /**
     * The account each of these transactions is in, for a plan item's "Paid from Riverbank
     * Checking".
     *
     * <p>One query for a whole log or month. Both rows are scoped on the household, so an id that
     * is not this household's simply has no row.
     */
    @Query(
            """
            select new com.budgetowl.transaction.persistence.TransactionAccount(
                t.id, a.id, a.name)
            from Transaction t, Account a
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.id = t.accountId
              and t.id in :ids
            """)
    List<TransactionAccount> accountsOf(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);

    /**
     * For each of these transfer legs, the account its other leg is in: where the money a goal
     * contribution records came <b>from</b>. A row that is not half of a transfer has no answer.
     */
    @Query(
            """
            select new com.budgetowl.transaction.persistence.TransactionAccount(
                t.id, a.id, a.name)
            from Transaction t, Transaction o, Account a
            where t.householdId = :householdId
              and o.householdId = :householdId
              and a.householdId = :householdId
              and t.id in :ids
              and t.transferGroupId is not null
              and o.transferGroupId = t.transferGroupId
              and o.id <> t.id
              and a.id = o.accountId
            """)
    List<TransactionAccount> otherLegAccountsOf(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);
}
