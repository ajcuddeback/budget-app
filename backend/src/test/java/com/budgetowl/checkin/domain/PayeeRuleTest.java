package com.budgetowl.checkin.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PayeeRuleTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID PAYEE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID DINING = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-00000000000e");
    private static final UUID ADA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID GRACE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID RULE = UUID.fromString("00000000-0000-0000-0000-000000000099");

    @Test
    void aCheckInRuleFollowsItsPayeeAndFilesUnderTheAnswer() {
        PayeeRule rule = PayeeRule.of(HOUSEHOLD, PAYEE, GROCERIES, ADA);

        assertThat(rule.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(rule.payeeId()).isEqualTo(PAYEE);
        assertThat(rule.categoryId()).isEqualTo(GROCERIES);
        assertThat(rule.createdBy()).isEqualTo(ADA);
        assertThat(rule.matchKind()).isNull();
        assertThat(rule.matchText()).isNull();
    }

    @Test
    void aCheckInRuleNeedsAHouseholdAPayeeAndACategory() {
        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.of(null, PAYEE, GROCERIES, ADA))
                .withMessage("householdId");
        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.of(HOUSEHOLD, null, GROCERIES, ADA))
                .withMessage("payeeId");
        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.of(HOUSEHOLD, PAYEE, null, ADA))
                .withMessage("categoryId");
    }

    @Test
    void aDifferentAnswerReplacesWhereThePayeeFilesAndWhoSaidSo() {
        PayeeRule rule = PayeeRule.of(HOUSEHOLD, PAYEE, GROCERIES, ADA);

        rule.fileUnder(DINING, GRACE);

        assertThat(rule.categoryId()).isEqualTo(DINING);
        assertThat(rule.createdBy()).isEqualTo(GRACE);
        assertThat(rule.payeeId()).isEqualTo(PAYEE);
    }

    @Test
    void aRuleFromTheRulesScreenCarriesEveryTermAndItsPosition() {
        PayeeRule rule = PayeeRule.matching(HOUSEHOLD, fullTerms(), 3, ADA);

        assertThat(rule.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(rule.payeeId()).isNull();
        assertThat(rule.matchKind()).isEqualTo(RuleMatchKind.STARTS_WITH);
        assertThat(rule.matchText()).isEqualTo("tesco");
        assertThat(rule.accountId()).isEqualTo(ACCOUNT);
        assertThat(rule.amountMin()).isEqualByComparingTo("5.00");
        assertThat(rule.amountMax()).isEqualByComparingTo("80.00");
        assertThat(rule.categoryId()).isEqualTo(GROCERIES);
        assertThat(rule.renameTo()).isEqualTo("Tesco");
        assertThat(rule.position()).isEqualTo(3);
        assertThat(rule.createdBy()).isEqualTo(ADA);
    }

    @Test
    void aRuleFromTheRulesScreenNeedsAHouseholdAKindAndText() {
        PayeeRule.Terms noKind = terms(null, "tesco");
        PayeeRule.Terms noText = terms(RuleMatchKind.EXACT, null);

        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.matching(null, fullTerms(), 0, ADA))
                .withMessage("householdId");
        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.matching(HOUSEHOLD, noKind, 0, ADA))
                .withMessage("matchKind");
        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.matching(HOUSEHOLD, noText, 0, ADA))
                .withMessage("matchText");
        assertThatNullPointerException()
                .isThrownBy(() -> PayeeRule.matching(HOUSEHOLD, null, 0, ADA))
                .withMessage("terms");
    }

    @Test
    void replacingWhileKeepingThePayeeKeepsFollowingThePayeeNotItsText() {
        PayeeRule rule = PayeeRule.of(HOUSEHOLD, PAYEE, GROCERIES, ADA);

        rule.replace(fullTerms(), true, GRACE);

        assertThat(rule.payeeId()).isEqualTo(PAYEE);
        assertThat(rule.matchKind()).isNull();
        assertThat(rule.matchText()).isNull();
        assertThat(rule.accountId()).isEqualTo(ACCOUNT);
        assertThat(rule.amountMin()).isEqualByComparingTo("5.00");
        assertThat(rule.amountMax()).isEqualByComparingTo("80.00");
        assertThat(rule.renameTo()).isEqualTo("Tesco");
        assertThat(rule.createdBy()).isEqualTo(GRACE);
    }

    @Test
    void replacingWithoutKeepingThePayeeTurnsItIntoATextMatch() {
        PayeeRule rule = PayeeRule.of(HOUSEHOLD, PAYEE, GROCERIES, ADA);

        rule.replace(fullTerms(), false, GRACE);

        assertThat(rule.payeeId()).isNull();
        assertThat(rule.matchKind()).isEqualTo(RuleMatchKind.STARTS_WITH);
        assertThat(rule.matchText()).isEqualTo("tesco");
    }

    @Test
    void keepingThePayeeOfARuleThatNamesNoneStillNeedsText() {
        PayeeRule rule = PayeeRule.matching(HOUSEHOLD, fullTerms(), 0, ADA);

        rule.replace(terms(RuleMatchKind.CONTAINS, "aldi"), true, GRACE);

        assertThat(rule.payeeId()).isNull();
        assertThat(rule.matchKind()).isEqualTo(RuleMatchKind.CONTAINS);
        assertThat(rule.matchText()).isEqualTo("aldi");
    }

    @Test
    void replacingClearsTermsTheNewOnesLeaveOut() {
        PayeeRule rule = PayeeRule.matching(HOUSEHOLD, fullTerms(), 0, ADA);

        rule.replace(terms(RuleMatchKind.EXACT, "aldi"), false, GRACE);

        assertThat(rule.accountId()).isNull();
        assertThat(rule.amountMin()).isNull();
        assertThat(rule.amountMax()).isNull();
        assertThat(rule.categoryId()).isNull();
        assertThat(rule.renameTo()).isNull();
    }

    @Test
    void movingARuleChangesOnlyItsPlaceInTheOrder() {
        PayeeRule rule = PayeeRule.matching(HOUSEHOLD, fullTerms(), 0, ADA);

        rule.moveTo(7);

        assertThat(rule.position()).isEqualTo(7);
        assertThat(rule.matchText()).isEqualTo("tesco");
    }

    @Test
    void neitherARuleNorItsTermsPrintThePayeeText() {
        PayeeRule rule = Ids.withId(PayeeRule.matching(HOUSEHOLD, fullTerms(), 0, ADA), RULE);

        assertThat(rule.toString()).isEqualTo("PayeeRule[id=" + RULE + "]");
        assertThat(fullTerms().toString()).isEqualTo("Terms[STARTS_WITH]");
        assertThat(rule.id()).isEqualTo(RULE);
    }

    private static PayeeRule.Terms fullTerms() {
        return new PayeeRule.Terms(
                RuleMatchKind.STARTS_WITH,
                "tesco",
                ACCOUNT,
                new BigDecimal("5.00"),
                new BigDecimal("80.00"),
                GROCERIES,
                "Tesco");
    }

    private static PayeeRule.Terms terms(RuleMatchKind kind, String text) {
        return new PayeeRule.Terms(kind, text, null, null, null, null, null);
    }
}
