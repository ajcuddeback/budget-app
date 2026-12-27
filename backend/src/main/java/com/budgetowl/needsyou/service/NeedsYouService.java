package com.budgetowl.needsyou.service;

import com.budgetowl.bank.service.BankMatchService;
import com.budgetowl.bankpair.service.BankPairService;
import com.budgetowl.bankpair.service.CardPaymentQuestions;
import com.budgetowl.bill.service.BillSuggestionService;
import com.budgetowl.billmatch.service.BillMatchInbox;
import com.budgetowl.card.service.CardPaymentExtras;
import com.budgetowl.planlink.service.PossibleClaimQuestions;
import com.budgetowl.transaction.service.LedgerFilter;
import com.budgetowl.transaction.service.TransactionService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Needs you"'s counts in one read (0.9.0), for the badges on the sidebar, the app bar and More.
 *
 * <p><b>No rule is decided here.</b> Each count comes from the service behind the read that lists
 * that kind, by its own query or from its own list, so the badge and the page can only disagree if
 * the page's read changes and this one is not told. {@code NeedsYouSummaryIT} and {@code
 * DemoFixtureIT} hold the two to the same figures.
 *
 * <p>Any member, a {@code VIEWER} too: it writes nothing. The household is each service's own,
 * resolved from the caller's verified membership; nothing here takes an id.
 */
@Service
public class NeedsYouService {

    private final BillMatchInbox billMatches;
    private final CardPaymentExtras cardExtras;
    private final CardPaymentQuestions cardPayments;
    private final PossibleClaimQuestions claims;
    private final BankMatchService bankMatches;
    private final BankPairService bankPairs;
    private final BillSuggestionService suggestions;
    private final TransactionService transactions;

    public NeedsYouService(
            BillMatchInbox billMatches,
            CardPaymentExtras cardExtras,
            CardPaymentQuestions cardPayments,
            PossibleClaimQuestions claims,
            BankMatchService bankMatches,
            BankPairService bankPairs,
            BillSuggestionService suggestions,
            TransactionService transactions) {
        this.billMatches = billMatches;
        this.cardExtras = cardExtras;
        this.cardPayments = cardPayments;
        this.claims = claims;
        this.bankMatches = bankMatches;
        this.bankPairs = bankPairs;
        this.suggestions = suggestions;
        this.transactions = transactions;
    }

    /**
     * Every count, read in one transaction so they describe one moment.
     *
     * @param sentToday the device's own date, as {@code GET /api/bill-suggestions} takes it, or
     *     null for the server's (ADR-0043)
     */
    @Transactional(readOnly = true)
    public NeedsYouSummary summary(UUID actorId, LocalDate sentToday) {
        BankPairService.QuestionCounts pairs = bankPairs.counts(actorId);
        return NeedsYouSummary.of(
                billMatches.askCount(actorId),
                cardExtras.asks(actorId).size(),
                cardPayments.questions(actorId).size(),
                claims.questions(actorId).size(),
                claims.heldAsks(actorId).size(),
                bankMatches.openCount(actorId),
                pairs.questions(),
                pairs.asks(),
                suggestions.list(actorId, sentToday).size(),
                transactions.count(actorId, LedgerFilter.uncategorised()));
    }
}
