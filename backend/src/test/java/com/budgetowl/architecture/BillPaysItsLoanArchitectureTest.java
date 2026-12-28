package com.budgetowl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.checkin.service.CheckInCompletion;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.planlink.service.AutomaticBillPayment;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.planlink.service.PossibleClaimQuestions;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.util.Set;

/**
 * The choke points of "a bill marked paid pays its loan down" (ADR-0086, amended for 0.8.2 after
 * the Tesla loan): a new way of marking a bill paid cannot be written beside them and forget the
 * loan, as the Transactions link did.
 *
 * <ul>
 *   <li>Only {@link BillService} sets a bill date paid ({@code markPaid}, {@code fillTransaction}).
 *       Every path reaches it through one of the few services below, which also decide the loan.
 *   <li>Only those services log the debt payment a bill date makes ({@code logForPlanLink}): the
 *       hand attach and its callers ({@link PlanLinkService}), the automatic marks ({@link
 *       AutomaticBillPayment}), Needs you's held dates ({@link PossibleClaimQuestions}) and the
 *       weekly check-in ({@link CheckInCompletion}). A new one is added here on purpose, with a row
 *       in {@code MoneyMovementMatrixIT}, whose {@code loansFollowTheirBills} then holds it to
 *       exactly one payment per paid date.
 * </ul>
 *
 * <p><b>The one rule they all ask</b> ({@code PlanLinkDebts.alreadyPaidNear}, ADR-0086 decision
 * 10): one real payment pays the loan down at most once, and a payment that really went to the loan
 * always pays it down. An absent {@code recordDebtPayment} pays when certain on the Transactions
 * link (the plan-link {@code POST}, the form's {@code planLink}), Needs you's <i>Mark paid</i> and
 * <i>Move it</i>, whatever the distance. The occurrence {@code PUT}, with a {@code transactionId}
 * or a {@code bankMatchToken}, keeps absent = never <b>on purpose</b>: it is the Bills sheet, which
 * phones a release behind start ticked and send nothing for when the person unticks it (the
 * security review of e4fd48dc, M2).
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
