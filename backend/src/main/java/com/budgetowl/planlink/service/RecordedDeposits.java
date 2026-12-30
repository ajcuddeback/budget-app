package com.budgetowl.planlink.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.planlink.persistence.PlanLinkRepository;
import com.budgetowl.planlink.service.PlanLinkViews.NotReplaceable;
import com.budgetowl.tag.persistence.TagRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionSplitRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Whether the deposit a paycheck's receipt recorded may give way to the bank's own row ("Use this
 * bank deposit instead", 0.10.2). One answer for the candidates, which say so before anyone taps,
 * and for the swap itself, which asks again once the rows and the source are locked.
 *
 * <p>The receipt owns what it recorded (ADR-0045), so removing it is the receipt's to do, exactly
 * as undo removes it. What undo will not delete, this will not either: a deposit the bank or a
 * statement has had its say on ({@code RECONCILED}, or an {@code external_id}), and one that has
 * become half of a transfer. It also refuses a deposit that is no longer exactly what the receipt
 * wrote ({@link NotReplaceable#EDITED}): removing it would quietly lose a person's change. The
 * person can delete that row in Transactions themselves, which says what they mean.
 */
@Component
public class RecordedDeposits {

    /**
     * How far the bank's row may be from the pay date, either way: the {@code received} list's
     * window and the swap's, one figure ({@link #withinWindow}).
     */
    public static final int WINDOW_DAYS = PlanLinkCandidateService.PICK_DAYS;

    private final TagRepository tags;
    private final TransactionSplitRepository splits;
    private final PayeeRepository payees;
    private final PlanLinkRepository links;

    public RecordedDeposits(
            TagRepository tags,
            TransactionSplitRepository splits,
            PayeeRepository payees,
            PlanLinkRepository links) {
        this.tags = tags;
        this.splits = splits;
        this.payees = payees;
        this.links = links;
    }

    /** Whether a row dated {@code rowDate} is near enough the pay date to stand in for it. */
    public static boolean withinWindow(LocalDate payDate, LocalDate rowDate) {
        return Math.abs(ChronoUnit.DAYS.between(payDate, rowDate)) <= WINDOW_DAYS;
    }

    /**
     * Refuses the swap, with nothing written, when the deposit may not go ({@code refusal}) or the
     * bank's row is outside the window ({@link NotReplaceable#TOO_FAR}): the write asks exactly
     * what the {@code received} list asked.
     *
     * @throws ConflictException {@code deposit-not-replaceable} with {@code params.reason}
     */
    public static void requireReplaceable(
            Optional<NotReplaceable> refusal, LocalDate payDate, LocalDate rowDate) {
        NotReplaceable reason =
                refusal.orElse(withinWindow(payDate, rowDate) ? null : NotReplaceable.TOO_FAR);
        if (reason != null) {
            throw new ConflictException(
                    ErrorCode.DEPOSIT_NOT_REPLACEABLE,
                    "this paycheck's recorded deposit can't be replaced",
                    Map.<String, Object>of("reason", reason.name()));
        }
    }

    /**
     * Why this recorded deposit may not be replaced, or empty when it may.
     *
     * <p>{@link NotReplaceable#EDITED} is any of: a category, a note, tags or a split on it; a date
     * other than the pay date; a payee other than the one named like the source (a source renamed
     * since reads as edited too, the safe side); an account other than the source's, when the
     * source has one (a source moved to another account since reads the same); or anything but the
     * receipt holding it (a bill, a debt payment, a goal contribution, an envelope entry, a metal
     * entry, a sold asset, a cash back, an investment move).
     *
     * @param deposit the transaction the receipt recorded, read in the caller's household, after
     *     its row lock where the caller writes
     * @param payDate the paycheck's date, which the recorded deposit was written on
     * @param sourceName the income source's name, which the recorded deposit's payee carries
     * @param sourceAccountId the source's account, or null when it has none
     */
    public Optional<NotReplaceable> refusal(
            UUID householdId,
            Transaction deposit,
            LocalDate payDate,
            String sourceName,
            UUID sourceAccountId) {
        if (deposit.isTransfer()) {
            return Optional.of(NotReplaceable.TRANSFER);
        }
        if (deposit.status() == TransactionStatus.RECONCILED) {
            return Optional.of(NotReplaceable.RECONCILED);
        }
        if (deposit.externalId().isPresent()) {
            return Optional.of(NotReplaceable.FROM_BANK);
        }
        boolean edited =
                deposit.categoryId().isPresent()
                        || deposit.note().filter(note -> !note.isBlank()).isPresent()
                        || !deposit.date().equals(payDate)
                        || (sourceAccountId != null && !sourceAccountId.equals(deposit.accountId()))
                        || !paidBySource(householdId, deposit, sourceName)
                        || splits.existsByHouseholdIdAndTransactionId(householdId, deposit.id())
                        || !tags.namesFor(householdId, List.of(deposit.id())).isEmpty()
                        || links.isHeldBesidesItsPaycheck(householdId, deposit.id());
        return edited ? Optional.of(NotReplaceable.EDITED) : Optional.empty();
    }

    /** The payee is the one a recorded deposit is written with: named like the source. */
    private boolean paidBySource(UUID householdId, Transaction deposit, String sourceName) {
        if (sourceName == null || deposit.payeeId().isEmpty()) {
            return false;
        }
        return payees.findByIdAndHouseholdId(deposit.payeeId().get(), householdId)
                .map(payee -> payee.name().strip().toLowerCase(Locale.ROOT))
                .filter(name -> name.equals(sourceName.strip().toLowerCase(Locale.ROOT)))
                .isPresent();
    }
}
