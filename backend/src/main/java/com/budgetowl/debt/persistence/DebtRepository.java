package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.Debt;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Debts.
 *
 * <p><b>Every method takes a {@code householdId} or the entity itself</b> — see {@code
 * AccountRepository} for the reasoning and {@code
 * ArchitectureTest.household_owned_data_is_unreachable_without_its_household} for what fails the
 * build if one does not. There is no {@code findById}: for a financial entity that method is the
 * bug ADR-0008 exists to prevent.
 *
 * <p><b>Not paged</b>, for the reason {@code BillRepository} gives: the debt plan ranks every debt
 * and its headline figures are sums over all of them, so a paged list would make the order and the
 * totals either wrong or a second query. {@code DebtService.MAXIMUM_PER_HOUSEHOLD} is the bound,
 * and it is a threat-model control rather than a tidiness rule — the plan projects both strategies
 * over every debt on one cheap request.
 *
 * <p>Sorting is fixed in the query, never taken from a parameter, and ends at the id so two debts
 * with the same name still come back in the same order on every read.
 */
public interface DebtRepository extends Repository<Debt, UUID> {

    Debt save(Debt debt);

    /** See {@code AccountRepository.saveAndFlush} — {@code @Version} is bumped at flush. */
    Debt saveAndFlush(Debt debt);

    /** Deletes the debt and, by {@code fk_debt_payments_debt}, its own payment history. */
    void delete(Debt debt);

    Optional<Debt> findByIdAndHouseholdId(UUID id, UUID householdId);

    /** The debt a bill pays off, if one does ({@code ux_debts_bill_id}). */
    Optional<Debt> findByHouseholdIdAndBillId(UUID householdId, UUID billId);

    /**
     * One household's debts, archived ones included or not.
     *
     * <p>An archived debt is still listed when asked for: it holds the history of what was paid
     * against it, and hiding it would make last year unexplainable. It takes no part in the plan.
     */
    @Query(
            """
            select d from Debt d
            where d.householdId = :householdId
              and (:includeArchived = true or d.archived = false)
            order by lower(d.name) asc, d.id asc
            """)
    List<Debt> findAllForHousehold(
            @Param("householdId") UUID householdId,
            @Param("includeArchived") boolean includeArchived);

    /**
     * The count the per-household cap consults before every insert.
     *
     * <p>Archived and paid-off debts count. The cap bounds the rows a household can create, and a
     * caller that could archive its way past it would have the amplification the cap exists to stop
     * (docs/features/debt-plan.md, Security considerations).
     */
    long countByHouseholdId(UUID householdId);

    /** Whether this card is already in the plan ({@code ux_debts_account_balance_from_account}). */
    boolean existsByHouseholdIdAndAccountIdAndBalanceFromAccountTrue(
            UUID householdId, UUID accountId);

    /**
     * Whether a debt that took over from {@code replacedId} (Follow the linked card, ADR-0092) is
     * still in the plan.
     */
    boolean existsByHouseholdIdAndReplacesDebtIdAndArchivedFalse(UUID householdId, UUID replacedId);

    /** The card-backed debts that took over from {@code replacedId}, archived ones included. */
    List<Debt> findByHouseholdIdAndReplacesDebtId(UUID householdId, UUID replacedId);

    /** The debt a card was added to the plan as, if it was. */
    Optional<Debt> findByHouseholdIdAndAccountIdAndBalanceFromAccountTrue(
            UUID householdId, UUID accountId);

    /**
     * The debts linked to an account, newest last: the card's ledger debt, if it is in the plan,
     * and any manually tracked debt held at it. Archived ones included; the caller says which it
     * wants.
     */
    @Query(
            """
            select d from Debt d
            where d.householdId = :householdId
              and d.accountId = :accountId
            order by d.balanceFromAccount desc, d.createdAt asc, d.id asc
            """)
    List<Debt> findHeldAt(
            @Param("householdId") UUID householdId, @Param("accountId") UUID accountId);
}
