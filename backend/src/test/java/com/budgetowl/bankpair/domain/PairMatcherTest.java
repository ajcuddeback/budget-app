package com.budgetowl.bankpair.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.bankpair.domain.PairMatcher.Outcome;
import com.budgetowl.bankpair.domain.PairMatcher.Row;
import com.budgetowl.bankpair.domain.PairMatcher.RowPair;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PairMatcherTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);
    private static final UUID CHECKING = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID CARD = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final UUID OTHER_CARD = UUID.fromString("00000000-0000-4000-8000-000000000004");

    /** A row whose line reads as a card payment, which every pair into a card needs. */
    private static Row row(UUID account, String amount, LocalDate date) {
        return row(account, amount, date, "USD", "AUTOPAY PAYMENT");
    }

    private static Row row(
            UUID account, String amount, LocalDate date, String currency, String text) {
        boolean card = account.equals(CARD) || account.equals(OTHER_CARD);
        return new Row(
                UUID.randomUUID(), account, card, currency, new BigDecimal(amount), date, text);
    }

    private static Outcome match(Row... rows) {
        return PairMatcher.match(List.of(rows), Set.of(), DAY.plusDays(2));
    }

    @Test
    void pairsTheCardsCreditWithTheBanksOutflowTwoDaysLater() {
        Row credit = row(CARD, "500.00", DAY);
        Row outflow = row(CHECKING, "-500.0000", DAY.plusDays(2));

        Outcome outcome = match(credit, outflow);

        assertThat(outcome.automatic())
                .singleElement()
                .satisfies(
                        pair -> {
                            assertThat(pair.out()).isEqualTo(outflow);
                            assertThat(pair.in()).isEqualTo(credit);
                        });
        assertThat(outcome.questions()).isEmpty();
        assertThat(outcome.waiting()).isEmpty();
        assertThat(outcome.pairs(RowPair.of(credit.id(), outflow.id()))).isTrue();
    }

    @Test
    void theWindowIsFiveDaysEitherWayAndNoMore() {
        Row credit = row(CARD, "50", DAY);
        assertThat(match(credit, row(CHECKING, "-50", DAY.plusDays(5))).automatic()).hasSize(1);
        assertThat(match(credit, row(CHECKING, "-50", DAY.minusDays(5))).automatic()).hasSize(1);
        assertThat(match(credit, row(CHECKING, "-50", DAY.plusDays(6))).automatic()).isEmpty();
        assertThat(match(credit, row(CHECKING, "-50", DAY.minusDays(6))).automatic()).isEmpty();
    }

    @Test
    void neverPairsUnequalAmountsTheSameSignOneAccountOrTwoCurrencies() {
        Row credit = row(CARD, "50", DAY);
        assertThat(match(credit, row(CHECKING, "-50.01", DAY)).automatic()).isEmpty();
        assertThat(match(credit, row(CHECKING, "50", DAY)).automatic()).isEmpty();
        assertThat(match(credit, row(CARD, "-50", DAY)).automatic()).isEmpty();
        assertThat(match(credit, row(CHECKING, "-50", DAY, "GBP", null)).automatic()).isEmpty();
        assertThat(PairMatcher.partners(credit, credit)).isFalse();
    }

    @Test
    void zeroIsNeverAMovement() {
        assertThat(match(row(CARD, "0", DAY), row(CHECKING, "0", DAY)).automatic()).isEmpty();
    }

    @Test
    void twoPossiblePayersAreAQuestionNeverAGuess() {
        Row credit = row(CARD, "500", DAY);
        Row checking = row(CHECKING, "-500", DAY.plusDays(2));
        Row savings = row(SAVINGS, "-500", DAY.plusDays(1));

        Outcome outcome = match(credit, checking, savings);

        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(
                        question -> {
                            assertThat(question.row()).isEqualTo(credit);
                            // Closest date first.
                            assertThat(question.candidates()).containsExactly(savings, checking);
                        });
        assertThat(outcome.questionAbout(credit.id())).isPresent();
        assertThat(outcome.questionAbout(checking.id())).isEmpty();
    }

    @Test
    void oneOutflowThatCouldHavePaidTwoCardsAsksFromTheLeavingSide() {
        Row checking = row(CHECKING, "-80", DAY);
        Row card = row(CARD, "80", DAY);
        Row otherCard = row(OTHER_CARD, "80", DAY.plusDays(1));

        Outcome outcome = match(checking, card, otherCard);

        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(
                        question -> {
                            assertThat(question.row()).isEqualTo(checking);
                            assertThat(question.candidates()).containsExactly(card, otherCard);
                        });
    }

    @Test
    void doubtOnBothSidesIsAskedOnlyAboutTheMoneyThatArrived() {
        Row card = row(CARD, "80", DAY);
        Row otherCard = row(OTHER_CARD, "80", DAY);
        Row checking = row(CHECKING, "-80", DAY);
        Row savings = row(SAVINGS, "-80", DAY);

        Outcome outcome = match(card, otherCard, checking, savings);

        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .extracting(PairMatcher.Question::row)
                .containsExactlyInAnyOrder(card, otherCard);
    }

    @Test
    void aRowWithOnePartnerThatIsItselfInDoubtIsNotPaired() {
        // The checking row's only partner is the card; but the card could also be savings.
        Row card = row(CARD, "80", DAY);
        Row checking = row(CHECKING, "-80", DAY);
        Row savings = row(SAVINGS, "-80", DAY.plusDays(3));

        Outcome outcome = match(card, checking, savings);

        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions()).extracting(PairMatcher.Question::row).containsExactly(card);
    }

    @Test
    void aRefusedPairIsNeitherMadeNorOffered() {
        Row credit = row(CARD, "500", DAY);
        Row checking = row(CHECKING, "-500", DAY);
        Row savings = row(SAVINGS, "-500", DAY);

        Outcome refusedOnly =
                PairMatcher.match(
                        List.of(credit, checking),
                        Set.of(RowPair.of(checking.id(), credit.id())),
                        DAY);
        assertThat(refusedOnly.automatic()).isEmpty();
        assertThat(refusedOnly.questions()).isEmpty();

        // With one of two refused, the other is unique and mutual.
        Outcome oneLeft =
                PairMatcher.match(
                        List.of(credit, checking, savings),
                        Set.of(RowPair.of(credit.id(), checking.id())),
                        DAY);
        assertThat(oneLeft.automatic())
                .singleElement()
                .satisfies(pair -> assertThat(pair.out()).isEqualTo(savings));
    }

    @Test
    void separatePaymentsOfDifferentAmountsPairIndependently() {
        Row first = row(CARD, "100", DAY);
        Row firstOut = row(CHECKING, "-100", DAY.plusDays(1));
        Row second = row(OTHER_CARD, "250", DAY);
        Row secondOut = row(CHECKING, "-250", DAY.plusDays(2));

        Outcome outcome = match(first, firstOut, second, secondOut);

        assertThat(outcome.automatic()).hasSize(2);
    }

    @Test
    void aSavingsTransferPairsLikeACardPayment() {
        Outcome outcome = match(row(SAVINGS, "200", DAY), row(CHECKING, "-200", DAY));

        assertThat(outcome.automatic()).hasSize(1);
        assertThat(outcome.waiting()).isEmpty();
    }

    @Test
    void aCardPaymentWithNothingToMatchWaitsThenAsks() {
        Row credit = row(CARD, "500", DAY, "USD", "AUTOMATIC PAYMENT - THANK YOU");

        Outcome waiting = PairMatcher.match(List.of(credit), Set.of(), DAY.plusDays(5));
        assertThat(waiting.waiting())
                .singleElement()
                .satisfies(one -> assertThat(one.state()).isEqualTo(PairMatcher.Waiting.WAITING));
        assertThat(waiting.waitingFor(credit.id())).isPresent();

        Outcome asked = PairMatcher.match(List.of(credit), Set.of(), DAY.plusDays(6));
        assertThat(asked.waiting())
                .singleElement()
                .satisfies(one -> assertThat(one.state()).isEqualTo(PairMatcher.Waiting.ASK));
    }

    @Test
    void onlyACardsArrivingPaymentWaits() {
        LocalDate today = DAY;
        assertThat(
                        PairMatcher.match(
                                        List.of(row(CARD, "20", DAY, "USD", "REFUND AMAZON")),
                                        Set.of(),
                                        today)
                                .waiting())
                .isEmpty();
        assertThat(
                        PairMatcher.match(
                                        List.of(row(CARD, "-20", DAY, "USD", "PAYMENT")),
                                        Set.of(),
                                        today)
                                .waiting())
                .isEmpty();
        assertThat(
                        PairMatcher.match(
                                        List.of(row(CHECKING, "20", DAY, "USD", "PAYMENT")),
                                        Set.of(),
                                        today)
                                .waiting())
                .isEmpty();
        assertThat(
                        PairMatcher.match(
                                        List.of(row(CARD, "20", DAY, "USD", null)), Set.of(), today)
                                .waiting())
                .isEmpty();
    }

    @Test
    void aCardPaymentWithTwoCandidatesIsAQuestionNotWaiting() {
        Row credit = row(CARD, "500", DAY, "USD", "PAYMENT THANK YOU");
        Outcome outcome = match(credit, row(CHECKING, "-500", DAY), row(SAVINGS, "-500", DAY));
        assertThat(outcome.waiting()).isEmpty();
        assertThat(outcome.questions()).hasSize(1);
    }

    @Test
    void readsCardPaymentWordsAsWholeWords() {
        assertThat(PairMatcher.looksLikeCardPayment("ONLINE PAYMENT, THANK YOU")).isTrue();
        assertThat(PairMatcher.looksLikeCardPayment("autopay")).isTrue();
        assertThat(PairMatcher.looksLikeCardPayment("Mobile pymt")).isTrue();
        assertThat(PairMatcher.looksLikeCardPayment("EPAYMENT RECEIVED")).isTrue();
        assertThat(PairMatcher.looksLikeCardPayment("PAYMENTSHOP")).isFalse();
        assertThat(PairMatcher.looksLikeCardPayment("PAYMENT REVERSAL")).isFalse();
        assertThat(PairMatcher.looksLikeCardPayment("CASH BACK REWARD")).isFalse();
        assertThat(PairMatcher.looksLikeCardPayment("STATEMENT CREDIT PAYMENT")).isFalse();
        assertThat(PairMatcher.looksLikeCardPayment(null)).isFalse();
        assertThat(PairMatcher.looksLikeCardPayment("")).isFalse();
    }

    @Test
    void aQuestionListsAtMostTenCandidates() {
        Row credit = row(CARD, "9", DAY);
        Row[] rows = new Row[12];
        rows[0] = credit;
        for (int i = 1; i < 12; i++) {
            rows[i] = row(UUID.randomUUID(), "-9", DAY);
        }
        assertThat(match(rows).questions().getFirst().candidates())
                .hasSize(PairMatcher.MAXIMUM_CANDIDATES);
    }

    @Test
    void rowPairsAreOneKeyEitherWayRound() {
        UUID one = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertThat(RowPair.of(one, other)).isEqualTo(RowPair.of(other, one));
    }

    @Test
    void aRowNeedsItsFields() {
        assertThatThrownBy(() -> new Row(null, CARD, true, "USD", BigDecimal.ONE, DAY, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(row(CARD, "1", DAY).toString()).doesNotContain("1.00").startsWith("Row[id=");
    }

    // ------------------------------------------------------------- clearly one movement

    @Test
    void aRefundOnTheCardIsNeverPairedOfferedOrAskedAbout() {
        Row refund = row(CARD, "42.17", DAY, "USD", "REFUND AMAZON");
        Row utility = row(CHECKING, "-42.17", DAY.plusDays(2), "USD", "CITY POWER");

        Outcome outcome = match(refund, utility);

        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions()).isEmpty();
        assertThat(outcome.waiting()).isEmpty();
    }

    @Test
    void rewardsCashBackAndInterestOnTheCardAreNeverPaired() {
        for (String text :
                List.of(
                        "CASH BACK REWARD",
                        "CASHBACK",
                        "INTEREST CHARGE REVERSAL",
                        "STATEMENT CREDIT")) {
            Outcome outcome =
                    match(
                            row(CARD, "25", DAY, "USD", text),
                            row(CHECKING, "-25", DAY, "USD", "PAYMENT"));
            assertThat(outcome.automatic()).as(text).isEmpty();
            assertThat(outcome.questions()).as(text).isEmpty();
        }
    }

    @Test
    void aCardCreditThatDoesNotReadAsAPaymentIsAskedWithItsOneCandidate() {
        Row credit = row(CARD, "60", DAY, "USD", "MERCHANT CREDIT");
        Row outflow = row(CHECKING, "-60", DAY, "USD", "CITY POWER");

        Outcome outcome = match(credit, outflow);

        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(
                        question -> {
                            assertThat(question.row()).isEqualTo(credit);
                            assertThat(question.candidates()).containsExactly(outflow);
                        });
    }

    @Test
    void theCardsLineMustReadAsAPaymentEvenWhenTheBanksDoes() {
        Row credit = row(CARD, "60", DAY, "USD", "THANK YOU");
        Row outflow = row(CHECKING, "-60", DAY, "USD", "CITI EPAYMENT");
        assertThat(match(credit, outflow).automatic()).hasSize(1);

        Row plain = row(CARD, "61", DAY, "USD", null);
        Row epay = row(CHECKING, "-61", DAY, "USD", "CITI EPAYMENT");
        Outcome asked = match(plain, epay);
        assertThat(asked.automatic()).isEmpty();
        assertThat(asked.questions())
                .singleElement()
                .satisfies(q -> assertThat(q.row()).isEqualTo(plain));
    }

    @Test
    void aCardPaymentNeverTakesABankRowFiledAsSomethingElse() {
        Row credit = row(CARD, "42.17", DAY, "USD", "PAYMENT");
        Row filed =
                new Row(
                        UUID.randomUUID(),
                        CHECKING,
                        false,
                        "USD",
                        new BigDecimal("-42.17"),
                        DAY.plusDays(1),
                        "CITY POWER",
                        true);
        Row filedPayment =
                new Row(
                        UUID.randomUUID(),
                        SAVINGS,
                        false,
                        "USD",
                        new BigDecimal("-43.00"),
                        DAY,
                        "CITI EPAYMENT",
                        true);

        Outcome outcome = match(credit, filed);
        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(
                        question -> {
                            assertThat(question.row()).isEqualTo(credit);
                            assertThat(question.candidates()).containsExactly(filed);
                        });
        // A filed bank row that itself reads as the card payment may still be paired.
        assertThat(match(row(CARD, "43.00", DAY, "USD", "PAYMENT"), filedPayment).automatic())
                .hasSize(1);
    }

    @Test
    void aCategorisedRowBetweenTwoBankAccountsIsAskedNotPaired() {
        Row in = row(SAVINGS, "200", DAY, "USD", "TRANSFER");
        Row filed =
                new Row(
                        UUID.randomUUID(),
                        CHECKING,
                        false,
                        "USD",
                        new BigDecimal("-200"),
                        DAY,
                        "RENT",
                        true);

        Outcome outcome = match(in, filed);

        assertThat(outcome.automatic()).isEmpty();
        // Amended 2026-12-30: asked about the money that left, which is what reads as spending:
        // "Transfer to Savings?"
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(
                        question -> {
                            assertThat(question.row()).isEqualTo(filed);
                            assertThat(question.candidates()).containsExactly(in);
                            assertThat(question.transfer()).isTrue();
                        });
        assertThat(PairMatcher.clearlyOneMovement(filed, in)).isFalse();
    }

    // ------------------------------------------------------------------ amended 2026-12-30

    private static final UUID JOINT_SAVINGS =
            UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID JOINT_CHECKING =
            UUID.fromString("00000000-0000-4000-8000-000000000012");

    private static Row bankRow(
            UUID account, String amount, String text, boolean categorised, String lastFour) {
        return new Row(
                UUID.randomUUID(),
                account,
                false,
                "USD",
                new BigDecimal(amount),
                DAY,
                text,
                categorised,
                lastFour);
    }

    @Test
    void anOverdraftWhoseCheckingSideARuleFiledIsPairedWhenEitherLineNamesTheOtherAccount() {
        // The owner's report: savings' line names checking's last four, and a rule filed the
        // checking side. Before 2026-12-30 that was a question about the checking row only, and the
        // savings row went on counting as spending.
        Row out =
                bankRow(
                        JOINT_SAVINGS,
                        "-612.40",
                        "Overdraft to Joint Checking Overdraft: To Joint Checking 4412",
                        false,
                        "2201");
        Row in = bankRow(JOINT_CHECKING, "612.40", "From Joint Savings Account", true, "4412");

        Outcome outcome = match(out, in);

        assertThat(outcome.automatic())
                .singleElement()
                .satisfies(
                        pair -> {
                            assertThat(pair.out()).isEqualTo(out);
                            assertThat(pair.in()).isEqualTo(in);
                        });
        assertThat(outcome.questions()).isEmpty();

        // The arriving line naming the leaving account is the same evidence.
        Row named =
                bankRow(JOINT_CHECKING, "612.40", "From Joint Savings Account 2201", true, "4412");
        Row plain = bankRow(JOINT_SAVINGS, "-612.40", "Overdraft to Joint Checking", true, "2201");
        assertThat(match(plain, named).automatic()).hasSize(1);
    }

    @Test
    void lastFourCountOnlyAsANumberOfTheirOwnAndOnlyWhenTheAccountsAreKnown() {
        // Named as an account number.
        assertThat(PairMatcher.namesLastFour("To Joint Checking 4412", "4412")).isTrue();
        assertThat(PairMatcher.namesLastFour("TO CHK x4412", "4412")).isTrue();
        assertThat(PairMatcher.namesLastFour("TO CHK XXXX4412", "4412")).isTrue();
        assertThat(PairMatcher.namesLastFour("TO CHK •4412.", "4412")).isTrue();
        assertThat(PairMatcher.namesLastFour("To acct ending 4412", "4412")).isTrue();
        assertThat(PairMatcher.namesLastFour("To account *4412,", "4412")).isTrue();
        assertThat(PairMatcher.namesLastFour("Transfer to (…4412)", "4412")).isTrue();
        // Never inside something else.
        assertThat(PairMatcher.namesLastFour("REF IB0A4412CD", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("REF 144120", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("REF 44123", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("Paid 4412.00 to savings", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("Transfer 12/28/2026", "2026")).isFalse();
        assertThat(PairMatcher.namesLastFour("Call 800-555-4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("Oakland CA 94103-4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("REF:4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("TIME 12:4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("SHELL #4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("CALL 800 555 4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("CALL (800) 555 4412", "4412")).isFalse();
        assertThat(PairMatcher.namesLastFour("To 4412", null)).isFalse();
        assertThat(PairMatcher.namesLastFour(null, "4412")).isFalse();

        // No last four known (shared with another linked account, or none set): still asked.
        Row out = bankRow(JOINT_SAVINGS, "-612.40", "To Joint Checking 4412", false, null);
        Row in = bankRow(JOINT_CHECKING, "612.40", "From savings", true, null);
        Outcome outcome = match(out, in);
        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(q -> assertThat(q.transfer()).isTrue());
    }

    @Test
    void toAndFromSayMoneyMovedOnlyBeforeAnAccountWordOrAMaskedNumber() {
        assertThat(PairMatcher.saysMoneyMoved("Transfer 4412")).isTrue();
        assertThat(PairMatcher.saysMoneyMoved("XFER x4412")).isTrue();
        assertThat(PairMatcher.saysMoneyMoved("Overdraft to Joint Checking")).isTrue();
        assertThat(PairMatcher.saysMoneyMoved("TO CHECKING 4412")).isTrue();
        assertThat(PairMatcher.saysMoneyMoved("From savings")).isTrue();
        assertThat(PairMatcher.saysMoneyMoved("To acct ending 4412")).isTrue();
        assertThat(PairMatcher.saysMoneyMoved("PAID TO x4412")).isTrue();
        // A merchant line has TO or FROM too.
        assertThat(PairMatcher.saysMoneyMoved("PAYMENT TO TESCO STORES 4412")).isFalse();
        assertThat(PairMatcher.saysMoneyMoved("REFUND FROM AMAZON")).isFalse();
        assertThat(PairMatcher.saysMoneyMoved("TO JOINT 4412")).isFalse();
        assertThat(PairMatcher.saysMoneyMoved(null)).isFalse();
    }

    @Test
    void aCheckOrAStoreNumberIsNoTransferWithoutAWordThatSaysMoneyMoved() {
        Row in = bankRow(JOINT_CHECKING, "4412.00", "From savings", true, "4412");
        for (String line :
                List.of(
                        "CHECK 4412",
                        "SHELL #4412",
                        "REF IB0A4412CD",
                        "PAID 4412.00",
                        "POS 12/28/4412",
                        "CALL 800-555-4412",
                        "MAIL 94103-4412")) {
            Row out = bankRow(JOINT_SAVINGS, "-4412.00", line, true, "2201");
            assertThat(PairMatcher.namesTheOther(out, in)).as(line).isFalse();
            assertThat(match(out, in).automatic()).as(line).isEmpty();
        }
        // The transfer word must be on the leaving line, and the digits must still be a token.
        assertThat(
                        PairMatcher.namesTheOther(
                                bankRow(
                                        JOINT_SAVINGS,
                                        "-4412.00",
                                        "To checking 4412",
                                        true,
                                        "2201"),
                                in))
                .isTrue();
        assertThat(
                        PairMatcher.namesTheOther(
                                bankRow(JOINT_SAVINGS, "-4412.00", "Checking 4412", true, "2201"),
                                in))
                .isFalse();
    }

    @Test
    void namingTheAccountNeverPairsInterestARefundOrTwoPartners() {
        Row interest = bankRow(JOINT_CHECKING, "12.00", "Interest from 2201", true, "4412");
        Row out = bankRow(JOINT_SAVINGS, "-12.00", "To 4412", true, "2201");
        assertThat(match(out, interest).automatic()).isEmpty();
        assertThat(match(out, interest).questions()).hasSize(1);

        // Two equal deposits: the leaving row is asked about, never guessed.
        Row leaving = bankRow(JOINT_SAVINGS, "-50.00", "To Joint Checking 4412", false, "2201");
        Row one = bankRow(JOINT_CHECKING, "50.00", "From savings", false, "4412");
        Row two = bankRow(CHECKING, "50.00", "From savings", false, "9911");
        Outcome outcome = match(leaving, one, two);
        assertThat(outcome.automatic()).isEmpty();
        assertThat(outcome.questions())
                .singleElement()
                .satisfies(
                        q -> {
                            assertThat(q.row()).isEqualTo(leaving);
                            assertThat(q.candidates()).containsExactlyInAnyOrder(one, two);
                            assertThat(q.transfer()).isFalse();
                        });
    }

    /** One linked card, Northbank Card at Northbank, ending 8812. */
    private static final List<PairMatcher.LinkedCard> USD_CARDS =
            List.of(
                    new PairMatcher.LinkedCard(
                            "USD", List.of("Northbank Card", "Northbank"), "8812"));

    private static final List<PairMatcher.LinkedCard> GBP_CARDS =
            List.of(new PairMatcher.LinkedCard("GBP", List.of("Northbank Card"), null));

    @Test
    void aPaymentWordAloneNeverWaitsForACard() {
        for (String line :
                List.of(
                        "CITY POWER PAYMENT",
                        "RENT PMT",
                        "AUTOPAY RIVERSIDE WATER",
                        "CAR LOAN PAYMENT",
                        "MORTGAGE PYMT",
                        "PAYMENT REF 88120",
                        "NORTHBANK AUTO PMT",
                        "NORTHBANK CARD LOAN PAYMENT",
                        "CREDIT CARD STUDENT LOAN")) {
            assertThat(PairMatcher.paysALinkedCard(line, USD_CARDS)).as(line).isFalse();
            Row row = bankRow(CHECKING, "-80.00", line, false, null);
            assertThat(PairMatcher.match(List.of(row), Set.of(), DAY, USD_CARDS).waiting())
                    .as(line)
                    .isEmpty();
        }
    }

    @Test
    void aGenericCardNameIsNoEvidence() {
        List<PairMatcher.LinkedCard> generic =
                List.of(
                        new PairMatcher.LinkedCard(
                                "USD", List.of("Card", "Credit Card Account"), null));
        assertThat(PairMatcher.paysALinkedCard("CARD PAYMENT TO TESCO STORES", generic)).isFalse();
        assertThat(PairMatcher.paysALinkedCard("CREDIT CARD ACCOUNT PMT", generic))
                .as("a card phrase is still a card phrase")
                .isTrue();
        Row tesco = bankRow(CHECKING, "-42.10", "CARD PAYMENT TO TESCO STORES", false, null);
        assertThat(PairMatcher.match(List.of(tesco), Set.of(), DAY, generic).waiting()).isEmpty();
    }

    @Test
    void aOneWordCardNameIsAShopsNameTooSoItIsNoEvidence() {
        List<PairMatcher.LinkedCard> named =
                List.of(new PairMatcher.LinkedCard("GBP", List.of("Tesco", "Apple"), null));
        assertThat(PairMatcher.paysALinkedCard("CARD PAYMENT TO TESCO STORES", named)).isFalse();
        assertThat(PairMatcher.paysALinkedCard("CARD PAYMENT TO APPLE.COM/BILL", named)).isFalse();
        List<PairMatcher.LinkedCard> twoWords =
                List.of(new PairMatcher.LinkedCard("GBP", List.of("Tesco Clubcard"), null));
        assertThat(PairMatcher.paysALinkedCard("PAYMENT TESCO CLUBCARD", twoWords)).isTrue();
    }

    @Test
    void autoPayWrittenAsTwoWordsIsAPaymentNotALoan() {
        assertThat(PairMatcher.paysALinkedCard("WF CREDIT CARD AUTO PAY", USD_CARDS)).isTrue();
        assertThat(PairMatcher.paysALinkedCard("AUTO PMT x8812", USD_CARDS)).isTrue();
        assertThat(PairMatcher.paysALinkedCard("NORTHBANK AUTO LOAN PMT", USD_CARDS)).isFalse();
        assertThat(PairMatcher.paysALinkedCard("CAPITAL ONE AUTO PMT", USD_CARDS)).isFalse();
    }

    @Test
    void aCardPhraseOrAPaymentNamingALinkedCardWaits() {
        for (String line :
                List.of(
                        "NORTHBANK CREDIT CRD",
                        "PAYMENT TO NORTHBANK •8812",
                        "CARDPMT 0042",
                        "ONLINE PMT NORTHBANK CARD",
                        "AUTOPAY x8812")) {
            assertThat(PairMatcher.paysALinkedCard(line, USD_CARDS)).as(line).isTrue();
        }
        // The card's four must still be a token, and a refund is never a payment.
        assertThat(PairMatcher.paysALinkedCard("PAYMENT REF 88120", USD_CARDS)).isFalse();
        assertThat(PairMatcher.paysALinkedCard("CREDIT CARD REFUND", USD_CARDS)).isFalse();
        assertThat(PairMatcher.paysALinkedCard("NORTHBANK CREDIT CRD", List.of())).isFalse();
    }

    @Test
    void theBanksSideOfACardPaymentWaitsForALinkedCardsSideWithinTheWindowOnly() {
        Row bankSide =
                bankRow(
                        CHECKING,
                        "-184.20",
                        "Northbank Credit Card ACH: NORTHBANK CREDIT CRD",
                        false,
                        null);

        Outcome waiting =
                PairMatcher.match(List.of(bankSide), Set.of(), DAY.plusDays(5), USD_CARDS);
        assertThat(waiting.waiting())
                .singleElement()
                .satisfies(
                        one -> {
                            assertThat(one.row()).isEqualTo(bankSide);
                            assertThat(one.state()).isEqualTo(PairMatcher.Waiting.WAITING);
                        });
        // Past the window: an ordinary row again, never "paid from outside".
        assertThat(
                        PairMatcher.match(List.of(bankSide), Set.of(), DAY.plusDays(6), USD_CARDS)
                                .waiting())
                .isEmpty();
        // No linked card that could send its side, or another currency: nothing to wait for.
        assertThat(PairMatcher.match(List.of(bankSide), Set.of(), DAY, List.of()).waiting())
                .isEmpty();
        assertThat(PairMatcher.match(List.of(bankSide), Set.of(), DAY, GBP_CARDS).waiting())
                .isEmpty();
        // A row somebody filed is theirs to say.
        Row filed = bankRow(CHECKING, "-184.20", "NORTHBANK CREDIT CRD", true, null);
        assertThat(PairMatcher.match(List.of(filed), Set.of(), DAY, USD_CARDS).waiting()).isEmpty();
        // An ordinary purchase never waits.
        Row coffee = bankRow(CHECKING, "-4.20", "Corner Cafe", false, null);
        assertThat(PairMatcher.match(List.of(coffee), Set.of(), DAY, USD_CARDS).waiting())
                .isEmpty();
    }

    @Test
    void aBanksOwnCardPaymentLineIsReadOnTheLeavingSideOnly() {
        assertThat(PairMatcher.looksLikeCardPaymentLeaving("ACH: NORTHBANK CREDIT CRD")).isTrue();
        assertThat(PairMatcher.looksLikeCardPaymentLeaving("Northbank Credit Card")).isTrue();
        assertThat(PairMatcher.looksLikeCardPaymentLeaving("CITI EPAYMENT")).isTrue();
        assertThat(PairMatcher.looksLikeCardPaymentLeaving("CREDIT CARD REFUND")).isFalse();
        assertThat(PairMatcher.looksLikeCardPaymentLeaving("Corner Cafe")).isFalse();
        assertThat(PairMatcher.looksLikeCardPaymentLeaving(null)).isFalse();
        // Money arriving on a card still needs a payment word.
        assertThat(PairMatcher.looksLikeCardPayment("NORTHBANK CREDIT CRD")).isFalse();

        // A bank row filed under a category that reads as a card payment pairs into the card.
        Row card = row(CARD, "184.20", DAY, "USD", "PAYMENT THANK YOU");
        Row bank =
                new Row(
                        UUID.randomUUID(),
                        CHECKING,
                        false,
                        "USD",
                        new BigDecimal("-184.20"),
                        DAY,
                        "ACH: NORTHBANK CREDIT CRD",
                        true);
        assertThat(match(card, bank).automatic()).hasSize(1);
    }

    @Test
    void theHappyPathStillPairsOnItsOwn() {
        Outcome card =
                match(
                        row(CARD, "500", DAY, "USD", "PAYMENT THANK YOU"),
                        row(CHECKING, "-500", DAY.plusDays(2), "USD", "CITI EPAYMENT"));
        Outcome transfer =
                match(row(SAVINGS, "80", DAY, "USD", null), row(CHECKING, "-80", DAY, "USD", null));

        assertThat(card.automatic()).hasSize(1);
        assertThat(card.questions()).isEmpty();
        assertThat(transfer.automatic()).hasSize(1);
    }

    @Test
    void namesANonPaymentAsAWholeWord() {
        assertThat(PairMatcher.mentionsNonPayment("REFUND")).isTrue();
        assertThat(PairMatcher.mentionsNonPayment("Interest charge")).isTrue();
        assertThat(PairMatcher.mentionsNonPayment("REFUNDABLE DEPOSIT")).isFalse();
        assertThat(PairMatcher.mentionsNonPayment(null)).isFalse();
    }
}
