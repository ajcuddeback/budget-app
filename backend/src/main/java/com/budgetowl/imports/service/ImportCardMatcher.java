package com.budgetowl.imports.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.imports.domain.CardPaymentText;
import com.budgetowl.imports.domain.ImportCardRule;
import com.budgetowl.imports.domain.ReadRow;
import com.budgetowl.imports.persistence.ImportCardRuleRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.PairCandidate;
import com.budgetowl.imports.service.Classified.CardChoice;
import com.budgetowl.imports.service.Classified.CardQuestion;
import com.budgetowl.imports.service.Classified.CardSide;
import com.budgetowl.imports.service.Classified.CardWhy;
import com.budgetowl.imports.service.Classified.Classification;
import com.budgetowl.imports.service.Classified.PairWith;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which rows of a statement are card payments, and which card (docs/features/file-import.md rule
 * 13, #65, ADR-0059). Read-only: it only <b>asks</b>. What the person answers is written by {@link
 * ImportWriter}, which recomputes this inside the commit and holds the answer to the preview's
 * digest.
 *
 * <p>An outgoing line in a <b>bank</b> account is recognised in this order, and the first to match
 * decides why a card is suggested: a saved rule for the line's payee text, then an open card's last
 * four digits as a whole word, then a card-payment phrase together with an issuer word (a card
 * whose name has the issuer's word is the one suggested). A suggestion is only ever a
 * pre-selection. An incoming line on a <b>card</b> is matched, one to one and closest date first,
 * to another account's outgoing row of the same amount within three days.
 *
 * <p>Both pairings look only at rows pairing would accept: not already half of a transfer, not
 * logged against an envelope or a bill.
 */
@Service
public class ImportCardMatcher implements ImportClassifier.CardQuestions {

    private final AccountRepository accounts;
    private final ImportCardRuleRepository rules;
    private final ImportLedgerRepository ledger;

    public ImportCardMatcher(
            AccountRepository accounts,
            ImportCardRuleRepository rules,
            ImportLedgerRepository ledger) {
        this.accounts = accounts;
        this.rules = rules;
        this.ledger = ledger;
    }

    /**
     * @param kinds each row's classification; only new and suspected rows are asked about
     * @return the question for each row that has one, by the row's position in the file
     */
    @Override
    @Transactional(readOnly = true)
    public Map<Integer, CardQuestion> ask(
            UUID householdId, Account account, List<ReadRow> rows, Classification[] kinds) {
        List<Integer> eligible = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            ReadRow row = rows.get(index);
            boolean open =
                    kinds[index] == Classification.NEW || kinds[index] == Classification.SUSPECTED;
            if (open && row.kind() == ReadRow.Kind.READY && row.amount().signum() != 0) {
                eligible.add(index);
            }
        }
        if (eligible.isEmpty()) {
            return Map.of();
        }
        List<Account> open =
                accounts.findEveryByHouseholdId(householdId).stream()
                        .filter(other -> !other.isArchived())
                        .filter(other -> other.currency().equals(account.currency()))
                        .filter(other -> !other.id().equals(account.id()))
                        .toList();
        return account.isCard()
                ? fromTheCardsSide(householdId, rows, eligible, open)
                : fromTheBanksSide(householdId, rows, eligible, open);
    }

    // ----------------------------------------------------------------------- the card's own side

    private Map<Integer, CardQuestion> fromTheCardsSide(
            UUID householdId, List<ReadRow> rows, List<Integer> eligible, List<Account> open) {
        Map<UUID, Account> others = new HashMap<>();
        for (Account other : open) {
            if (!other.isCard()) {
                others.put(other.id(), other);
            }
        }
        List<Integer> incoming =
                eligible.stream().filter(index -> rows.get(index).amount().signum() > 0).toList();
        if (others.isEmpty() || incoming.isEmpty()) {
            return Map.of();
        }
        List<PairCandidate> candidates =
                candidates(householdId, others.keySet(), false, rows, incoming);
        Map<Integer, Integer> matched = match(rows, incoming, candidates);
        Map<Integer, CardQuestion> questions = new LinkedHashMap<>();
        for (int index : incoming) {
            Integer at = matched.get(index);
            if (at != null) {
                PairCandidate found = candidates.get(at);
                questions.put(
                        index,
                        new CardQuestion(
                                CardSide.CARD,
                                null,
                                null,
                                List.of(),
                                new PairWith(
                                        found.transactionId(),
                                        found.date(),
                                        found.accountId(),
                                        others.get(found.accountId()).name())));
            }
        }
        return questions;
    }

    // ------------------------------------------------------------------------ the bank's own side

    private Map<Integer, CardQuestion> fromTheBanksSide(
            UUID householdId, List<ReadRow> rows, List<Integer> eligible, List<Account> open) {
        List<Account> cards =
                open.stream()
                        .filter(Account::isCard)
                        .sorted(
                                Comparator.comparing(
                                                (Account card) ->
                                                        card.name().toLowerCase(Locale.ROOT))
                                        .thenComparing(Account::id))
                        .toList();
        if (cards.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Account> byId = new HashMap<>();
        cards.forEach(card -> byId.put(card.id(), card));
        Map<String, UUID> ruled = new HashMap<>();
        for (ImportCardRule rule : rules.findAllByHouseholdId(householdId)) {
            if (byId.containsKey(rule.cardAccountId())) {
                ruled.put(rule.pattern(), rule.cardAccountId());
            }
        }

        Map<Integer, Recognised> recognised = new LinkedHashMap<>();
        for (int index : eligible) {
            ReadRow row = rows.get(index);
            if (row.amount().signum() > 0) {
                continue;
            }
            Recognised found = recognise(row, cards, ruled);
            if (found != null) {
                recognised.put(index, found);
            }
        }
        if (recognised.isEmpty()) {
            return Map.of();
        }

        List<Integer> asked = List.copyOf(recognised.keySet());
        List<PairCandidate> candidates = candidates(householdId, byId.keySet(), true, rows, asked);
        Map<UUID, List<PairCandidate>> byCard = new HashMap<>();
        for (PairCandidate candidate : candidates) {
            byCard.computeIfAbsent(candidate.accountId(), key -> new ArrayList<>()).add(candidate);
        }
        // One run per card: a card's own row can be claimed by one line, whatever the other cards
        // do.
        Map<UUID, Map<Integer, PairCandidate>> pairs = new HashMap<>();
        for (Map.Entry<UUID, List<PairCandidate>> entry : byCard.entrySet()) {
            Map<Integer, Integer> matched = match(rows, asked, entry.getValue());
            Map<Integer, PairCandidate> chosen = new HashMap<>();
            matched.forEach((index, at) -> chosen.put(index, entry.getValue().get(at)));
            pairs.put(entry.getKey(), chosen);
        }

        Map<Integer, CardQuestion> questions = new LinkedHashMap<>();
        for (Map.Entry<Integer, Recognised> entry : recognised.entrySet()) {
            int index = entry.getKey();
            List<CardChoice> choices = new ArrayList<>(cards.size());
            for (Account card : cards) {
                PairCandidate pair = pairs.getOrDefault(card.id(), Map.of()).get(index);
                choices.add(
                        new CardChoice(
                                card.id(),
                                card.name(),
                                card.lastFour().orElse(null),
                                pair == null
                                        ? null
                                        : new PairWith(
                                                pair.transactionId(),
                                                pair.date(),
                                                card.id(),
                                                card.name())));
            }
            questions.put(
                    index,
                    new CardQuestion(
                            CardSide.BANK,
                            entry.getValue().suggested(),
                            entry.getValue().why(),
                            choices,
                            null));
        }
        return questions;
    }

    /** What recognised a line, and the card that gives, if exactly one does. */
    private record Recognised(CardWhy why, UUID suggested) {}

    private static Recognised recognise(ReadRow row, List<Account> cards, Map<String, UUID> ruled) {
        String key = CardPaymentText.normalise(row.payee());
        UUID byRule = key == null ? null : ruled.get(key);
        if (byRule != null) {
            return new Recognised(CardWhy.RULE, byRule);
        }
        String text = CardPaymentText.words(row.payee(), row.note());
        List<Account> named =
                cards.stream()
                        .filter(
                                card ->
                                        card.lastFour()
                                                .filter(
                                                        four ->
                                                                CardPaymentText.containsLastFour(
                                                                        text, four))
                                                .isPresent())
                        .toList();
        if (!named.isEmpty()) {
            return new Recognised(
                    CardWhy.LAST_FOUR, named.size() == 1 ? named.getFirst().id() : null);
        }
        if (CardPaymentText.hasPhrase(text)) {
            Set<List<String>> issuers = CardPaymentText.issuersIn(text);
            if (!issuers.isEmpty()) {
                List<Account> called =
                        cards.stream()
                                .filter(
                                        card ->
                                                issuers.stream()
                                                        .anyMatch(
                                                                issuer ->
                                                                        CardPaymentText.nameIs(
                                                                                card.name(),
                                                                                issuer)))
                                .collect(Collectors.toList());
                return new Recognised(
                        CardWhy.ISSUER, called.size() == 1 ? called.getFirst().id() : null);
            }
        }
        return null;
    }

    // ----------------------------------------------------------------------------------- helpers

    private List<PairCandidate> candidates(
            UUID householdId,
            Set<UUID> accountIds,
            boolean positive,
            List<ReadRow> rows,
            List<Integer> asked) {
        LocalDate from = null;
        LocalDate to = null;
        for (int index : asked) {
            LocalDate date = rows.get(index).date();
            from = from == null || date.isBefore(from) ? date : from;
            to = to == null || date.isAfter(to) ? date : to;
        }
        return ledger.findUnpairedBetween(
                householdId,
                accountIds,
                positive,
                from.minusDays(ImportClassifier.RESEMBLANCE_DAYS),
                to.plusDays(ImportClassifier.RESEMBLANCE_DAYS));
    }

    /** Rows to candidates, one to one: row index to candidate position. */
    private static Map<Integer, Integer> match(
            List<ReadRow> rows, List<Integer> asked, List<PairCandidate> candidates) {
        List<NearestMatcher.Item> sides = new ArrayList<>(asked.size());
        for (int index : asked) {
            ReadRow row = rows.get(index);
            sides.add(new NearestMatcher.Item(index, row.date(), row.amount().abs()));
        }
        List<NearestMatcher.Item> others = new ArrayList<>(candidates.size());
        for (int position = 0; position < candidates.size(); position++) {
            PairCandidate candidate = candidates.get(position);
            others.add(
                    new NearestMatcher.Item(position, candidate.date(), candidate.amount().abs()));
        }
        return NearestMatcher.match(sides, others, ImportClassifier.RESEMBLANCE_DAYS);
    }
}
