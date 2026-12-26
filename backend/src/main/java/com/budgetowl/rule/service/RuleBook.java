package com.budgetowl.rule.service;

import com.budgetowl.checkin.domain.PayeeRule;
import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.checkin.persistence.PayeeRuleRepository;
import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.rule.persistence.RuleLedger;
import com.budgetowl.rule.persistence.RuleLedger.CategoryName;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * A household's rules, ready to match: one query for the rules, one for the names a payee rule
 * follows, one for the categories (docs/features/transaction-rules.md, rule 12).
 *
 * <p>Called by the import, the bank sync and the Rules screen, inside their own transactions. It
 * checks no role: reading the rules is something every member may do, and each caller has already
 * checked whether it may write the rows the rules are about to label.
 */
@Component
public class RuleBook {

    private final PayeeRuleRepository rules;
    private final RuleLedger ledger;

    public RuleBook(PayeeRuleRepository rules, RuleLedger ledger) {
        this.rules = rules;
        this.ledger = ledger;
    }

    /** The rules as they stand, for one household. */
    public Book load(UUID householdId) {
        List<PayeeRule> ordered = rules.findOrdered(householdId);
        if (ordered.isEmpty()) {
            return Book.EMPTY;
        }
        Set<UUID> payees = new HashSet<>();
        for (PayeeRule rule : ordered) {
            if (rule.matchKind() == null && rule.payeeId() != null) {
                payees.add(rule.payeeId());
            }
        }
        Map<UUID, String> payeeNames = ledger.payeeNames(householdId, payees);
        Map<UUID, CategoryName> categories = ledger.categories(householdId);
        List<Candidate> candidates = new ArrayList<>(ordered.size());
        Map<UUID, String> shown = new HashMap<>();
        for (PayeeRule rule : ordered) {
            RuleMatchKind kind = rule.matchKind();
            String text = rule.matchText();
            if (kind == null) {
                kind = RuleMatchKind.EXACT;
                text = payeeNames.get(rule.payeeId());
            }
            if (text == null) {
                // A payee rule whose payee is gone is about to go with it (ON DELETE CASCADE).
                continue;
            }
            CategoryName category =
                    rule.categoryId() == null ? null : categories.get(rule.categoryId());
            // A rule whose category is archived still matches and renames, and files nothing
            // until the category is restored (rule 2).
            UUID files = category == null || category.archived() ? null : category.id();
            candidates.add(
                    new Candidate(
                            rule.id(),
                            kind,
                            RuleMatcher.fold(text),
                            rule.accountId(),
                            rule.amountMin(),
                            rule.amountMax(),
                            files,
                            rule.renameTo(),
                            rule.investmentAssetId()));
            shown.put(rule.id(), text);
        }
        Map<UUID, String> categoryNames = new HashMap<>();
        categories.forEach((id, category) -> categoryNames.put(id, category.name()));
        Map<UUID, Candidate> byId = new HashMap<>();
        candidates.forEach(candidate -> byId.put(candidate.id(), candidate));
        return new Book(RuleMatcher.of(candidates), byId, shown, categoryNames);
    }

    /**
     * One household's rules, loaded once.
     *
     * @param shown each rule's text as the person wrote it (or its payee's name), for the review
     */
    public record Book(
            RuleMatcher matcher,
            Map<UUID, Candidate> byId,
            Map<UUID, String> shown,
            Map<UUID, String> categoryNames) {

        static final Book EMPTY = new Book(RuleMatcher.of(List.of()), Map.of(), Map.of(), Map.of());

        /** The first rule a row meets, whether or not it changes anything. */
        public Optional<Candidate> first(String payee, UUID accountId, BigDecimal amount) {
            return matcher.first(payee, accountId, amount);
        }

        /** What a rule does to this new row, when the first rule it meets changes anything. */
        public Optional<Candidate> place(String payee, UUID accountId, BigDecimal amount) {
            if (matcher.isEmpty()) {
                return Optional.empty();
            }
            return matcher.first(payee, accountId, amount).filter(Candidate::acts);
        }

        @Override
        public String toString() {
            return "Book[" + shown.size() + " rules]";
        }
    }
}
