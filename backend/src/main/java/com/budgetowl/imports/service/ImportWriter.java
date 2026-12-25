package com.budgetowl.imports.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.card.service.NewLumpSum;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.RedactedThrowable;
import com.budgetowl.imports.domain.CsvMapping;
import com.budgetowl.imports.domain.FileReading;
import com.budgetowl.imports.domain.ImportBatch;
import com.budgetowl.imports.domain.ImportCounts;
import com.budgetowl.imports.domain.ReadRow;
import com.budgetowl.imports.persistence.ImportBatchRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPayees;
import com.budgetowl.imports.persistence.LedgerDetail;
import com.budgetowl.imports.service.Classified.CardChoice;
import com.budgetowl.imports.service.Classified.CardQuestion;
import com.budgetowl.imports.service.Classified.CardSide;
import com.budgetowl.imports.service.Classified.Classification;
import com.budgetowl.imports.service.ImportDecisions.CardKind;
import com.budgetowl.imports.service.ImportDecisions.CardPart;
import com.budgetowl.imports.service.ImportDecisions.RowAnswer;
import com.budgetowl.imports.service.ImportDecisions.RowCard;
import com.budgetowl.imports.service.ImportDecisions.Same;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.rule.service.RuleBook;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionsCreated;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one import: the batch and every accepted row, in <b>one database transaction</b>, or
 * nothing at all (docs/features/file-import.md rule 1, ADR-0037).
 *
 * <p>Inside that transaction it locks what the answers name, re-reads the account, re-classifies
 * the file against the ledger as it is now, and compares the digest with the one the person was
 * shown. Doing all of it in the same transaction as the insert narrows the window a concurrent
 * import could slip through; the unique indexes close it. A race lost on {@code
 * ux_transactions_household_external_id}, on the batch's digest or on a lump sum's bank line rolls
 * back every row, the batch and any payee this commit created, and is answered {@code 409
 * import-preview-stale}.
 *
 * <p><b>Locks, in one order</b> (rule 13, "Security"): the cards the answers name, in id order,
 * before anything is read; then the recorded rows an answer adopts or pairs, in id order, once the
 * classification says which they are. Pay a card, pairing and undo take cards before rows too, so
 * an import commit racing any of them queues rather than deadlocks, and finds the items the other
 * paid already paid.
 *
 * <p><b>What is written</b>: every {@code NEW} row, plus each suspected duplicate the person
 * answered "New one" (or, for a client that knows only the old flags, included). Every row is
 * {@code CLEARED} (a statement lists what the bank processed), has no category (it lands in "Needs
 * a category"), carries its {@code external_id} and the batch's id, and is attached to nothing — no
 * bill occurrence, envelope entry or debt payment (rule 10). Beyond that, and only for a row the
 * person answered (ADR-0059): a "Same one" adopts the recorded row ({@link ImportAdopter}), and a
 * card answer writes what Pay a card writes or pairs the line with the card's own row ({@link
 * ImportCardWriter}).
 */
@Service
public class ImportWriter {

    private static final String DUPLICATE_ROW_INDEX = "ux_transactions_household_external_id";
    private static final String DUPLICATE_BATCH_INDEX = "uq_import_batches_household_digest";
    private static final String DUPLICATE_GROUP_INDEX =
            "ux_card_payment_groups_household_account_external_id";

    private final AccountRepository accounts;
    private final ImportBatchRepository batches;
    private final ImportLedgerRepository ledger;
    private final ImportPayees payees;
    private final ImportClassifier classifier;
    private final ImportMappingService mappings;
    private final TransactionRepository transactions;
    private final ImportAdopter adopter;
    private final ImportCardWriter cardWriter;
    private final ApplicationEventPublisher events;
    private final RuleBook ruleBook;
    private final InvestmentMoveService investmentMoves;

    /**
     * Eleven collaborators, above the style guide's "about five": three are the parts of rule 13
     * (reading a row under its lock, adopting it, paying or pairing a card), kept out of this class
     * so it holds the order of one commit in one place, which is what a reviewer needs to read in
     * one piece; the last is the household's rules (#97), loaded once per commit.
     */
    public ImportWriter(
            AccountRepository accounts,
            ImportBatchRepository batches,
            ImportLedgerRepository ledger,
            ImportPayees payees,
            ImportClassifier classifier,
            ImportMappingService mappings,
            TransactionRepository transactions,
            ImportAdopter adopter,
            ImportCardWriter cardWriter,
            ApplicationEventPublisher events,
            RuleBook ruleBook,
            InvestmentMoveService investmentMoves) {
        this.investmentMoves = investmentMoves;
        this.accounts = accounts;
        this.batches = batches;
        this.ledger = ledger;
        this.payees = payees;
        this.classifier = classifier;
        this.mappings = mappings;
        this.transactions = transactions;
        this.adopter = adopter;
        this.cardWriter = cardWriter;
        this.events = events;
        this.ruleBook = ruleBook;
    }

    /** What the person decided, and what to save alongside. */
    public record Decisions(
            String previewDigest,
            boolean includeSuspected,
            Map<Integer, Boolean> overrides,
            List<RowAnswer> answers,
            List<RowCard> cardPayments,
            Set<Integer> skipRules,
            CsvMapping mappingToSave,
            String charsetToSave,
            boolean invertSign,
            List<String> headerLabels) {

        @Override
        public String toString() {
            return "Decisions[overrides="
                    + overrides.size()
                    + ", answers="
                    + answers.size()
                    + ", cardPayments="
                    + cardPayments.size()
                    + "]";
        }
    }

    /** The batch written, and the classification it was written from. */
    public record Written(ImportBatch batch, ImportClassifier.Result classification) {}

    /** A card payment to pay: the line, and each card's share. */
    private record Pay(Classified line, List<NewLumpSum.Line> shares, UUID rememberedCard) {}

    /** A line to pair with a recorded row, and the card the pair is a payment of. */
    private record Pairing(
            Classified line,
            UUID partnerId,
            UUID partnerAccountId,
            java.time.LocalDate partnerDate,
            UUID cardId) {}

    /**
     * @throws ConflictException {@code import-preview-stale} when the digest no longer matches or a
     *     concurrent commit won; {@code account-archived}
     * @throws com.budgetowl.common.InvalidRequestException {@code validation-failed} for an
     *     override that names anything but a suspected duplicate, an answer to a question the
     *     preview did not ask, a card the preview did not offer, or a split that does not add up
     * @throws NotFoundException for a card that is not this household's
     */
    @Transactional
    public Written write(
            UUID actorId,
            UUID householdId,
            UUID accountId,
            FileReading reading,
            Decisions decisions) {
        Account account =
                accounts.findByIdAndHouseholdId(accountId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the account is archived; restore it to import");
        }

        // Cards first, in id order, before anything is read (rule 13, "Security"). Every id is
        // resolved through the household: another household's is a 404, whether or not it exists.
        Map<UUID, Account> lockedCards = lockCards(householdId, account, decisions);

        ImportClassifier.Result classification = classifier.classify(householdId, account, reading);
        if (!classification.digest().equals(decisions.previewDigest())) {
            throw stale();
        }

        Map<Integer, Classified> byRecord = new HashMap<>();
        for (Classified row : classification.rows()) {
            byRecord.put(row.row().record(), row);
        }
        for (Integer record : decisions.overrides().keySet()) {
            Classified named = byRecord.get(record);
            if (named == null || named.classification() != Classification.SUSPECTED) {
                // Only a suspected duplicate is the person's to decide. An exact duplicate is
                // already in the ledger; an unreadable row has nothing to write.
                throw ImportSettingsReader.invalid("overrides", "only a suspected duplicate");
            }
        }
        Map<Integer, Same> answers = answersByRow(decisions.answers(), byRecord);
        Map<Integer, RowCard> cardAnswers = cardsByRow(decisions.cardPayments(), byRecord);

        List<Classified> ordinary = new ArrayList<>();
        List<Classified> adopted = new ArrayList<>();
        List<Pay> pays = new ArrayList<>();
        List<Pairing> pairings = new ArrayList<>();
        Map<Integer, UUID> remembered = new HashMap<>();
        int duplicate = 0;
        int excluded = 0;
        int unreadable = 0;
        int zero = 0;
        for (Classified row : classification.rows()) {
            switch (row.classification()) {
                case NEW -> {
                    plan(
                            account,
                            row,
                            cardAnswers.get(row.row().record()),
                            ordinary,
                            pays,
                            pairings);
                }
                case SUSPECTED -> {
                    Same chosen = answers.get(row.row().record());
                    if (chosen == null) {
                        // An older client: the flag decides, and "include" means New one.
                        chosen =
                                decisions
                                                .overrides()
                                                .getOrDefault(
                                                        row.row().record(),
                                                        decisions.includeSuspected())
                                        ? Same.NEW
                                        : Same.SKIP;
                    }
                    switch (chosen) {
                        case SAME -> {
                            adopted.add(row);
                            duplicate++;
                        }
                        case NEW ->
                                plan(
                                        account,
                                        row,
                                        cardAnswers.get(row.row().record()),
                                        ordinary,
                                        pays,
                                        pairings);
                        case SKIP -> excluded++;
                    }
                }
                case DUPLICATE -> duplicate++;
                case UNREADABLE -> unreadable++;
                case ZERO -> zero++;
            }
        }
        Set<String> saidNew = new HashSet<>();
        for (Classified row : classification.rows()) {
            if (row.classification() == Classification.SUSPECTED && row.externalId() != null) {
                saidNew.add(row.externalId());
            }
        }
        events.publishEvent(new ImportedAsNew(householdId, saidNew));
        for (Pay pay : pays) {
            if (pay.rememberedCard() != null) {
                remembered.put(pay.line().row().record(), pay.rememberedCard());
            }
        }
        for (Pairing pairing : pairings) {
            if (pairing.line().card().side() == CardSide.BANK) {
                remembered.put(pairing.line().row().record(), pairing.cardId());
            }
        }
        int written = ordinary.size() + pays.size() + pairings.size();
        ImportCounts counts = new ImportCounts(written, duplicate, excluded, unreadable, zero);

        try {
            ImportBatch batch =
                    batches.saveAndFlush(
                            ImportBatch.record(
                                    account,
                                    actorId,
                                    reading.format(),
                                    decisions.previewDigest(),
                                    counts));

            // The household's rules, as they stand now, for the plain rows only (#97, rule 4): an
            // adopted row is the household's own, and a pair or card payment has an owner.
            Map<Integer, Candidate> placed = new HashMap<>();
            if (!ordinary.isEmpty()) {
                RuleBook.Book book = ruleBook.load(householdId);
                for (Classified row : ordinary) {
                    if (decisions.skipRules().contains(row.row().record())) {
                        continue;
                    }
                    book.place(row.row().payee(), account.id(), row.row().amount())
                            .ifPresent(rule -> placed.put(row.row().record(), rule));
                }
            }

            // Payees for the rows that keep one: an ordinary row, and a recorded row that has none
            // yet. A line that becomes a transfer has no payee (ADR-0033), so none is made for it.
            Set<String> names = payeeNames(ordinary);
            placed.values().stream()
                    .map(Candidate::renameTo)
                    .filter(Objects::nonNull)
                    .forEach(names::add);
            for (Classified row : adopted) {
                if (row.likelyMatch().adoptable().payee() && row.row().payee() != null) {
                    names.add(row.row().payee());
                }
            }
            Map<String, UUID> payeeIds = payees.getOrCreate(householdId, names);

            // Recorded rows next, in id order, after the cards.
            Map<UUID, Transaction> rows = lockRows(householdId, adopted, pairings);
            Map<UUID, LedgerDetail> details = new HashMap<>();
            if (!adopted.isEmpty()) {
                List<UUID> ids = new ArrayList<>();
                adopted.forEach(row -> ids.add(row.likelyMatch().transactionId()));
                for (LedgerDetail detail : ledger.details(householdId, ids)) {
                    details.put(detail.transactionId(), detail);
                }
            }
            for (Classified row : adopted) {
                UUID target = row.likelyMatch().transactionId();
                adopter.adopt(
                        householdId,
                        batch.id(),
                        rows.get(target),
                        details.get(target),
                        row,
                        payeeIds);
            }
            for (Pairing pairing : pairings) {
                requirePairable(rows.get(pairing.partnerId()), pairing);
            }

            Transaction last = null;
            List<UUID> plainRows = new ArrayList<>();
            Map<Transaction, UUID> toMove = new java.util.LinkedHashMap<>();
            for (Classified row : ordinary) {
                Transaction plain = transactionFor(account, batch, row, payeeIds);
                Candidate rule = placed.get(row.row().record());
                if (rule != null) {
                    // A rule only labels the row being written (rule 5): category and payee.
                    if (rule.categoryId() != null) {
                        plain.fileUnder(rule.categoryId());
                    }
                    if (rule.renameTo() != null) {
                        plain.payTo(payeeIds.get(rule.renameTo()));
                    }
                }
                last = ledger.save(plain);
                if (rule != null && rule.investmentId() != null) {
                    toMove.put(last, rule.investmentId());
                } else {
                    plainRows.add(last.id());
                }
            }
            if (last != null) {
                ledger.saveAndFlush(last);
            }
            // A rule may file a row as money moved to or from an investment (#161), once it is
            // written. Never waiting for an investment a member holds: this import holds its
            // account, and a row it cannot file now is left for a person.
            toMove.forEach(
                    (filedRow, investment) -> {
                        if (!investmentMoves.fileByRule(
                                householdId, investment, filedRow, null, false)) {
                            plainRows.add(filedRow.id());
                        }
                    });
            Map<Integer, Transaction> toPair = new HashMap<>();
            for (Pairing pairing : pairings) {
                Transaction line = transactionFor(account, batch, pairing.line(), Map.of());
                toPair.put(pairing.line().row().record(), ledger.saveAndFlush(line));
            }

            for (Pay pay : pays) {
                cardWriter.pay(actorId, account, batch.id(), pay.line(), pay.shares());
            }
            for (Pairing pairing : pairings) {
                cardWriter.pair(
                        actorId,
                        householdId,
                        batch.id(),
                        toPair.get(pairing.line().row().record()),
                        rows.get(pairing.partnerId()),
                        lockedCards.get(pairing.cardId()));
            }
            if (!plainRows.isEmpty()) {
                // Handled after this commit, in transactions of their own, so a charge rule's bill
                // lock never joins the debts this write holds. Only the plain rows: pairs, card
                // payments and adopted rows have owners already (#112).
                events.publishEvent(new TransactionsCreated(householdId, actorId, plainRows));
            }
            remembered.forEach(
                    (record, card) ->
                            cardWriter.remember(
                                    householdId, byRecord.get(record).row().payee(), card));

            if (decisions.mappingToSave() != null) {
                mappings.saveWithCommit(
                        account,
                        decisions.mappingToSave(),
                        decisions.charsetToSave(),
                        decisions.invertSign(),
                        decisions.headerLabels());
            }
            return new Written(batch, classification);
        } catch (DataIntegrityViolationException lost) {
            // Never logged with its message: a constraint's DETAIL carries the failing row, which
            // here is a line of somebody's bank statement (docs/memory/gotchas.md).
            String constraint = RedactedThrowable.violatedConstraint(lost).orElse("");
            if (DUPLICATE_ROW_INDEX.equals(constraint)
                    || DUPLICATE_BATCH_INDEX.equals(constraint)
                    || DUPLICATE_GROUP_INDEX.equals(constraint)) {
                throw stale();
            }
            throw lost;
        }
    }

    // ------------------------------------------------------------------------------- locking

    /**
     * This import's account, then the cards the answers name, each locked once, the rest in id
     * order. Not a card (or not the household's) is refused before anything else is said.
     */
    private Map<UUID, Account> lockCards(UUID householdId, Account account, Decisions decisions) {
        SortedSet<UUID> named = new TreeSet<>();
        for (RowCard card : decisions.cardPayments()) {
            if (card.cardAccountId() != null) {
                named.add(card.cardAccountId());
            }
            for (CardPart part : card.parts()) {
                if (part.cardAccountId() == null) {
                    throw ImportSettingsReader.invalid("cardPayments", "a part names a card");
                }
                named.add(part.cardAccountId());
            }
        }
        return lockAccounts(accounts, householdId, account.id(), named);
    }

    /**
     * The import's own account and the cards its answers name, as one set locked in UUID order, the
     * order every writer takes accounts in ({@code TransactionLockOrderTest}). The own account is
     * always in it: two commits of one statement queue on it, so the second sees what the first
     * wrote (and is stale) rather than writing the line again. Taking it first, ahead of the order,
     * could deadlock with a transfer or a check-in holding one of those cards.
     *
     * @throws NotFoundException for an account that is not this household's
     */
    public static Map<UUID, Account> lockAccounts(
            AccountRepository accounts, UUID householdId, UUID own, Collection<UUID> named) {
        SortedSet<UUID> all = new TreeSet<>(named);
        all.add(own);
        Map<UUID, Account> locked = new HashMap<>();
        for (UUID id : all) {
            locked.put(
                    id,
                    accounts.findByIdAndHouseholdIdForUpdate(id, householdId)
                            .orElseThrow(() -> new NotFoundException("no such account")));
        }
        return locked;
    }

    /** Every recorded row an answer acts on, locked in id order after the cards. */
    private Map<UUID, Transaction> lockRows(
            UUID householdId, List<Classified> adopted, List<Pairing> pairings) {
        SortedSet<UUID> ids = new TreeSet<>();
        adopted.forEach(row -> ids.add(row.likelyMatch().transactionId()));
        pairings.forEach(pairing -> ids.add(pairing.partnerId()));
        Map<UUID, Transaction> locked = new HashMap<>();
        for (UUID id : ids) {
            locked.put(
                    id,
                    transactions
                            .findByIdAndHouseholdIdForUpdate(id, householdId)
                            // A row somebody deleted since the preview is a changed ledger.
                            .orElseThrow(ImportWriter::stale));
        }
        return locked;
    }

    /** The partner is still the unpaired row of the same size on the account the preview named. */
    private static void requirePairable(Transaction partner, Pairing pairing) {
        if (partner.isTransfer()
                || !partner.accountId().equals(pairing.partnerAccountId())
                // The date the digest covered: a row moved since the preview is a changed ledger.
                || !partner.date().equals(pairing.partnerDate())
                || partner.amount().abs().compareTo(pairing.line().row().amount().abs()) != 0) {
            throw stale();
        }
    }

    // --------------------------------------------------------------------------------- answers

    private static Map<Integer, Same> answersByRow(
            List<RowAnswer> answers, Map<Integer, Classified> byRecord) {
        Map<Integer, Same> named = new HashMap<>();
        for (RowAnswer answer : answers) {
            Classified row = byRecord.get(answer.row());
            if (row == null || row.likelyMatch() == null || answer.answer() == null) {
                // Only a likely match is asked "Same one?".
                throw ImportSettingsReader.invalid("answers", "only a likely match is answered");
            }
            if (answer.answer() == Same.SAME && !row.likelyMatch().sameOffered()) {
                // A row that carries a bank identity, or an import wrote, is never adopted.
                throw ImportSettingsReader.invalid("answers", "not offered for that row");
            }
            if (named.put(answer.row(), answer.answer()) != null) {
                throw ImportSettingsReader.invalid("answers", "a row is answered once");
            }
        }
        return named;
    }

    private Map<Integer, RowCard> cardsByRow(
            List<RowCard> cards, Map<Integer, Classified> byRecord) {
        Map<Integer, RowCard> named = new HashMap<>();
        for (RowCard card : cards) {
            Classified row = byRecord.get(card.row());
            if (row == null || row.card() == null || card.kind() == null) {
                throw ImportSettingsReader.invalid(
                        "cardPayments", "only a card payment the preview asked about is answered");
            }
            if (named.put(card.row(), card) != null) {
                throw ImportSettingsReader.invalid("cardPayments", "a row is answered once");
            }
        }
        return named;
    }

    /**
     * Sorts a row that will be written into an ordinary row, a card payment or a pairing, holding
     * the answer to what the preview offered for it.
     */
    private void plan(
            Account account,
            Classified row,
            RowCard answer,
            List<Classified> ordinary,
            List<Pay> pays,
            List<Pairing> pairings) {
        if (answer == null || answer.kind() == CardKind.NOT_CARD) {
            if (answer != null && (answer.cardAccountId() != null || !answer.parts().isEmpty())) {
                throw ImportSettingsReader.invalid("cardPayments", "not a card payment names none");
            }
            ordinary.add(row);
            return;
        }
        CardQuestion asked = row.card();
        boolean bankSide = asked.side() == CardSide.BANK;
        switch (answer.kind()) {
            case CARD -> {
                CardChoice card = offered(asked, answer.cardAccountId());
                if (!bankSide || card == null || !answer.parts().isEmpty()) {
                    throw notOffered();
                }
                BigDecimal amount = row.row().amount().abs();
                pays.add(
                        new Pay(
                                row,
                                List.of(new NewLumpSum.Line(card.accountId(), plain(amount))),
                                card.accountId()));
            }
            case SPLIT -> {
                if (!bankSide || answer.cardAccountId() != null) {
                    throw notOffered();
                }
                pays.add(new Pay(row, split(account, row, asked, answer.parts()), null));
            }
            case PAIR -> {
                if (bankSide) {
                    CardChoice card = offered(asked, answer.cardAccountId());
                    if (card == null || card.pairWith() == null || !answer.parts().isEmpty()) {
                        throw notOffered();
                    }
                    pairings.add(
                            new Pairing(
                                    row,
                                    card.pairWith().transactionId(),
                                    card.pairWith().accountId(),
                                    card.pairWith().date(),
                                    card.accountId()));
                } else {
                    if (answer.cardAccountId() != null
                            || !answer.parts().isEmpty()
                            || asked.pairWith() == null) {
                        throw notOffered();
                    }
                    pairings.add(
                            new Pairing(
                                    row,
                                    asked.pairWith().transactionId(),
                                    asked.pairWith().accountId(),
                                    asked.pairWith().date(),
                                    account.id()));
                }
            }
            case NOT_CARD -> ordinary.add(row);
        }
    }

    /** Two to five distinct offered cards whose shares add up to the line, exactly. */
    private static List<NewLumpSum.Line> split(
            Account account, Classified row, CardQuestion asked, List<CardPart> parts) {
        if (parts.size() < 2 || parts.size() > 5) {
            throw ImportSettingsReader.invalid("cardPayments", "a split names two to five cards");
        }
        Set<UUID> seen = new HashSet<>();
        List<NewLumpSum.Line> shares = new ArrayList<>(parts.size());
        Money total = Money.zero(account.currency());
        for (CardPart part : parts) {
            if (offered(asked, part.cardAccountId()) == null || !seen.add(part.cardAccountId())) {
                throw notOffered();
            }
            Money share =
                    AmountText.parse(
                            part.amount(),
                            account.currency(),
                            AmountText.Sign.POSITIVE,
                            "cardPayments");
            total = total.plus(share);
            shares.add(new NewLumpSum.Line(part.cardAccountId(), plain(share.amount())));
        }
        if (total.amount().compareTo(row.row().amount().abs()) != 0) {
            throw ImportSettingsReader.invalid("cardPayments", "the shares add up to the line");
        }
        return shares;
    }

    private static CardChoice offered(CardQuestion asked, UUID cardAccountId) {
        return cardAccountId == null ? null : asked.choice(cardAccountId);
    }

    private static com.budgetowl.common.InvalidRequestException notOffered() {
        return ImportSettingsReader.invalid(
                "cardPayments", "an answer the preview did not offer for that row");
    }

    private static String plain(BigDecimal amount) {
        return amount.toPlainString();
    }

    // ---------------------------------------------------------------------------------- rows

    private static Transaction transactionFor(
            Account account, ImportBatch batch, Classified classified, Map<String, UUID> payeeIds) {
        ReadRow row = classified.row();
        Transaction transaction =
                Transaction.of(
                        account,
                        row.date(),
                        Money.of(row.amount(), account.currency()),
                        TransactionStatus.CLEARED);
        transaction.payTo(row.payee() == null ? null : payeeIds.get(row.payee()));
        transaction.annotate(row.note());
        transaction.importedAs(classified.externalId());
        transaction.importedIn(batch.id());
        return transaction;
    }

    private static Set<String> payeeNames(List<Classified> rows) {
        Set<String> names = new LinkedHashSet<>();
        for (Classified row : rows) {
            Optional.ofNullable(row.row().payee()).ifPresent(names::add);
        }
        return names;
    }

    /** Package-private: the adopter refuses a row that is no longer what was shown the same way. */
    static ConflictException stale() {
        return new ConflictException(
                ErrorCode.IMPORT_PREVIEW_STALE, "the ledger changed since the preview");
    }
}
