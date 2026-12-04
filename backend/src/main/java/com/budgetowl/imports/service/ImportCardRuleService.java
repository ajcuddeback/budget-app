package com.budgetowl.imports.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.imports.domain.ImportCardRule;
import com.budgetowl.imports.persistence.ImportCardRuleRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The card payment rules saved for a card, listed and removed on the card's page (docs/features/
 * file-import.md rule 13, #65). A rule is made by an import (see {@link ImportCardWriter}), never
 * here, and is only ever a pre-selection.
 *
 * <p>Any member reads; removing needs {@code OWNER} or {@code MEMBER}, checked before the card is
 * looked up. The card is resolved through the caller's household and so is the rule, which must
 * also belong to that card: another household's, or another card's, is a {@code 404}.
 */
@Service
public class ImportCardRuleService {

    private static final Logger log = LoggerFactory.getLogger(ImportCardRuleService.class);

    private final ImportCardRuleRepository rules;
    private final AccountRepository accounts;
    private final MembershipService memberships;

    public ImportCardRuleService(
            ImportCardRuleRepository rules,
            AccountRepository accounts,
            MembershipService memberships) {
        this.rules = rules;
        this.accounts = accounts;
        this.memberships = memberships;
    }

    /** A rule as the card's page shows it. */
    public record RuleView(UUID id, UUID cardAccountId, String pattern, Instant createdAt) {

        @Override
        public String toString() {
            return "RuleView[id=" + id + "]";
        }
    }

    @Transactional(readOnly = true)
    public List<RuleView> list(UUID actorId, UUID cardAccountId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        Account card = requireCard(cardAccountId, householdId);
        return rules
                .findAllByHouseholdIdAndCardAccountIdOrderByPatternAscIdAsc(householdId, card.id())
                .stream()
                .map(
                        rule ->
                                new RuleView(
                                        rule.id(),
                                        rule.cardAccountId(),
                                        rule.pattern(),
                                        rule.createdAt()))
                .toList();
    }

    @Transactional
    public void delete(UUID actorId, UUID cardAccountId, UUID ruleId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Account card = requireCard(cardAccountId, householdId);
        ImportCardRule rule =
                rules.findByIdAndHouseholdId(ruleId, householdId)
                        .filter(found -> found.cardAccountId().equals(card.id()))
                        .orElseThrow(() -> new NotFoundException("no such rule"));
        rules.delete(rule);
        log.info(
                "import card rule deleted householdId={} accountId={} ruleId={} byUserId={}",
                householdId,
                card.id(),
                rule.id(),
                actorId);
    }

    private Account requireCard(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .filter(Account::isCard)
                .orElseThrow(() -> new NotFoundException("no such card"));
    }
}
