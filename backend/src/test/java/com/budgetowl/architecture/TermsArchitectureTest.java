package com.budgetowl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.service.DebtTermsHistoryService;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.util.Set;

/**
 * A bill's amount terms and a debt's terms are effective-dated (ADR-0056), so the {@code bills} and
 * {@code debts} columns that used to hold them are only a mirror of the row in force on the day of
 * the last write, kept for a release that reads them.
 *
 * <p>A reader that goes on reading a column silently answers <em>today's</em> terms for a past
 * month, which is exactly the defect the change fixes and the kind nobody notices in a review. So
 * the getters are unreadable outside the two terms services (and the entities themselves): every
 * other reader asks them for a date or a month.
 */
@AnalyzeClasses(packages = "com.budgetowl", importOptions = ImportOption.DoNotIncludeTests.class)
class TermsArchitectureTest {

    private static final Set<String> BILL_DATED =
            Set.of("expectedAmount", "amountVaries", "tolerance");

    private static final Set<String> DEBT_DATED =
            Set.of(
                    "apr",
                    "minimumPayment",
                    "payment",
                    "monthsLeft",
                    "payoffMonth",
                    "hasEnteredHorizon",
                    "isOverDetermined",
                    "hasBothFacesOfTheHorizon",
                    "originalTermMonths",
                    "escrowPerPayment",
                    "insurancePerPayment",
                    "feesPerPayment",
                    "extraPerMonth");

    private static DescribedPredicate<JavaMethodCall> callOf(Class<?> owner, Set<String> names) {
        return new DescribedPredicate<>(
                "a call of a dated getter of " + owner.getSimpleName() + " " + names) {
            @Override
            public boolean test(JavaMethodCall call) {
                return call.getTargetOwner().isEquivalentTo(owner)
                        && names.contains(call.getName());
            }
        };
    }

    @ArchTest
    static final ArchRule bill_amount_terms_are_read_only_through_the_terms_service =
            noClasses()
                    .that()
                    .doNotBelongToAnyOf(BillTermsHistoryService.class, Bill.class)
                    .should()
                    .callMethodWhere(callOf(Bill.class, BILL_DATED))
                    .because(
                            "ADR-0056: the bills columns mirror the row in force on the day of the"
                                    + " last write; ask BillTermsHistoryService for the terms on a"
                                    + " date");

    @ArchTest
    static final ArchRule debt_terms_are_read_only_through_the_terms_service =
            noClasses()
                    .that()
                    .doNotBelongToAnyOf(DebtTermsHistoryService.class, Debt.class)
                    .should()
                    .callMethodWhere(callOf(Debt.class, DEBT_DATED))
                    .because(
                            "ADR-0056: the debts columns mirror the row in force on the day of the"
                                    + " last write; ask DebtTermsHistoryService for the terms in a"
                                    + " month");

    /**
     * The guard on the guard: the rules above only name the getters that exist. A new accessor of a
     * dated column on the entity would be unwatched until somebody remembered to list it here.
     */
    @ArchTest
    static final ArchRule the_entities_declare_no_unlisted_accessor_of_a_dated_column =
            methods()
                    .that()
                    .areDeclaredIn(Bill.class)
                    .and()
                    .arePublic()
                    .and()
                    .haveNameMatching("expected.*|.*[Vv]ar(y|ies).*|.*[Tt]olerance.*")
                    .should()
                    .haveNameMatching(String.join("|", BILL_DATED) + "|expect|variesBy")
                    .allowEmptyShould(true)
                    .because(
                            "a new accessor of a dated bill column must be added to the list above");
}
