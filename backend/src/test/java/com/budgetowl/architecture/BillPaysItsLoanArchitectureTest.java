package com.budgetowl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.checkin.service.CheckInCompletion;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.planlink.service.AutomaticBillPayment;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.planlink.service.PossibleClaimQuestions;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.Set;

/**
 * The choke points of "a bill marked paid pays its loan down" (ADR-0086, amended for 0.8.2 after
 * the AutoFin loan): a new way of marking a bill paid cannot be written beside them and forget the
 * loan, as the Transactions link did.
 *
 * <ul>
 *   <li>Only {@link BillService} sets a bill date paid ({@code markPaid}, {@code fillTransaction}).
 *       Every path reaches it through one of the few services below, which also decide the loan.
 *   <li>Only those services log the debt payment a bill date makes ({@code logForPlanLink}): the
 *       hand attach and its callers ({@link PlanLinkService}), the automatic marks ({@link
 *       AutomaticBillPayment}), Needs you's held dates ({@link PossibleClaimQuestions}) and the
 *       weekly check-in ({@link CheckInCompletion}). A new one is added here on purpose, with a row
 *       in {@code MoneyMovementMatrixIT}, whose oracle states what it adds to the loan.
 * </ul>
 *
 * <p><b>The one rule</b> ({@code PlanLinkDebts.verdict}, ADR-0086 decision 10, claim-based): one
 * real payment pays the loan down at most once, a payment that really went to the loan always pays
 * it down, and ambiguity is never silent. Every payment answers one bill date (its stored claim)
 * and a row stands for one real payment: a payment that answers the chosen date means nothing more
 * is logged; one that may be this row's ({@code mayBe}) holds the pay-down back and Needs you asks.
 * It reads stored claims only: a typed payment's bill date is decided once, as it is written (V100,
 * decision 14). <b>Every writer of a bill date's loan payment asks it</b> ({@link
 * BillClaims#verdict}, or a door onto it): the hand links ({@link PlanLinkService}: the plan-link,
 * the form's {@code planLink}, Needs you's <i>Mark paid</i>, the occurrence {@code PUT}'s link),
 * the automatic marks ({@link AutomaticBillPayment}, which holds and asks on anything but nothing),
 * the check-in's attach and the extra offer ({@code PlanLinkService.linkedPayment}), Needs you's
 * questions ({@link PossibleClaimQuestions}, which logs only on the person's own answer) and
 * recording a held date ({@link DebtPaymentService}). The occurrence {@code PUT} keeps absent =
 * never <b>on purpose</b>: it is the Bills sheet, which phones a release behind start ticked and
 * send nothing for when the person unticks it (the security review of e4fd48dc, M2).
 */
@AnalyzeClasses(packages = "com.budgetowl", importOptions = ImportOption.DoNotIncludeTests.class)
class BillPaysItsLoanArchitectureTest {

    private static DescribedPredicate<JavaMethodCall> callOf(Class<?> owner, Set<String> names) {
        return new DescribedPredicate<>("a call of " + owner.getSimpleName() + " " + names) {
            @Override
            public boolean test(JavaMethodCall call) {
                return call.getTargetOwner().isEquivalentTo(owner)
                        && names.contains(call.getName());
            }
        };
    }

    /** Whether the class calls any of these methods, on any of these owners. */
    private static boolean calls(JavaClass javaClass, Set<Class<?>> owners, Set<String> names) {
        return javaClass.getMethodCallsFromSelf().stream()
                .anyMatch(
                        call ->
                                owners.stream().anyMatch(call.getTargetOwner()::isEquivalentTo)
                                        && names.contains(call.getName()));
    }

    /** A call of the one rule: {@link BillClaims#verdict}, or a door that asks it and only it. */
    private static boolean asksTheOneRule(JavaClass javaClass) {
        return calls(javaClass, Set.of(BillClaims.class), Set.of("verdict"))
                || calls(javaClass, Set.of(PlanLinkService.class), Set.of("linkedPayment"))
                || javaClass.getMethodCallsFromSelf().stream()
                        .anyMatch(
                                call ->
                                        call.getTargetOwner()
                                                        .getName()
                                                        .equals(
                                                                "com.budgetowl.planlink.service"
                                                                        + ".PlanLinkDebts")
                                                && call.getName().equals("verdict"));
    }

    private static final DescribedPredicate<JavaClass> LOGS_A_BILL_DATES_LOAN_PAYMENT =
            new DescribedPredicate<>("log a bill date's loan payment (logForPlanLink)") {
                @Override
                public boolean test(JavaClass javaClass) {
                    return calls(
                            javaClass, Set.of(DebtPaymentService.class), Set.of("logForPlanLink"));
                }
            };

    private static final ArchCondition<JavaClass> ASK_THE_ONE_RULE =
            new ArchCondition<>("ask the one rule (BillClaims.verdict)") {
                @Override
                public void check(JavaClass javaClass, ConditionEvents events) {
                    events.add(
                            new SimpleConditionEvent(
                                    javaClass,
                                    asksTheOneRule(javaClass),
                                    javaClass.getName()
                                            + " logs a bill date's loan payment without asking"
                                            + " BillClaims.verdict"));
                }
            };

    @ArchTest
    static final ArchRule every_loan_payment_writer_asks_the_one_rule =
            classes()
                    .that(LOGS_A_BILL_DATES_LOAN_PAYMENT)
                    .should(ASK_THE_ONE_RULE)
                    .because(
                            "ADR-0086, decision 14 (round 5): one rule decides whether a bill"
                                    + " date's payment is already on the loan, and every writer"
                                    + " asks it, the automatic marks included");

    @ArchTest
    static final ArchRule only_the_bill_service_sets_a_bill_date_paid =
            noClasses()
                    .that()
                    .doNotBelongToAnyOf(BillService.class, BillOccurrence.class)
                    .should()
                    .callMethodWhere(
                            callOf(BillOccurrence.class, Set.of("markPaid", "fillTransaction")))
                    .because(
                            "ADR-0086: a bill date is paid through BillService, reached from the"
                                    + " services that also decide the loan behind the bill");

    @ArchTest
    static final ArchRule only_the_known_paths_log_a_bill_dates_loan_payment =
            noClasses()
                    .that()
                    .doNotBelongToAnyOf(
                            DebtPaymentService.class,
                            PlanLinkService.class,
                            AutomaticBillPayment.class,
                            PossibleClaimQuestions.class,
                            CheckInCompletion.class)
                    .should()
                    .callMethodWhere(callOf(DebtPaymentService.class, Set.of("logForPlanLink")))
                    .because(
                            "ADR-0086 (0.8.2): every way a bill is marked paid pays its loan down"
                                    + " exactly once; a new one is named here and given a row in"
                                    + " MoneyMovementMatrixIT");
}
