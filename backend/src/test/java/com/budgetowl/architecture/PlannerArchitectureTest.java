package com.budgetowl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.budgetowl.bill.service.BillInputs;
import com.budgetowl.debt.service.DebtInputs;
import com.budgetowl.envelope.service.EnvelopeInputs;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.goal.service.GoalInputs;
import com.budgetowl.income.service.IncomeInputs;
import com.budgetowl.period.service.PeriodSummaryService;
import com.budgetowl.period.service.PlanInputs;
import com.budgetowl.period.service.UnplannedInputs;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaConstructorCall;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.time.YearMonth;
import java.util.UUID;

/**
 * What keeps scenario data out of the real plan (ADR-0061). The planner is an overlay on a
 * read-only copy of the plan, and these rules make the ways around that unwritable rather than
 * merely unreviewed.
 */
@AnalyzeClasses(packages = "com.budgetowl", importOptions = ImportOption.DoNotIncludeTests.class)
class PlannerArchitectureTest {

    @ArchTest
    static final ArchRule only_the_planner_service_uses_the_planners_repositories =
            noClasses()
                    .that()
                    .resideOutsideOfPackages("com.budgetowl.planner.service..")
                    .and()
                    .resideOutsideOfPackages("com.budgetowl.planner.persistence..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.budgetowl.planner.persistence..")
                    .because(
                            "scenario rows are read and written only by the planner's service, so"
                                    + " nothing else can see a scenario");

    @ArchTest
    static final ArchRule nothing_outside_the_planner_depends_on_the_planner =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("com.budgetowl.planner..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.budgetowl.planner..")
                    .because(
                            "What's left, the check-in, Home, the reports and imports are the live"
                                    + " plan's readers, and none of them may take a scenario or its"
                                    + " overlay as input");

    @ArchTest
    static final ArchRule the_planner_never_calls_the_envelope_fill =
            noClasses()
                    .that()
                    .resideInAPackage("com.budgetowl.planner..")
                    .should()
                    .callMethod(EnvelopeService.class, "fill", UUID.class, YearMonth.class)
                    .orShould()
                    .callMethod(EnvelopeService.class, "periods", UUID.class)
                    .because(
                            "the live summary endpoint writes repeating copies into the month it"
                                    + " reads (ADR-0051); a planner read looks months ahead and must"
                                    + " write nothing");

    @ArchTest
    static final ArchRule only_the_summary_and_the_overlay_build_the_plan_inputs =
            noClasses()
                    .that()
                    .doNotHaveFullyQualifiedName(PeriodSummaryService.class.getName())
                    .and()
                    .doNotHaveFullyQualifiedName("com.budgetowl.planner.service.ScenarioOverlay")
                    .should()
                    .callConstructor(
                            PlanInputs.class,
                            YearMonth.class,
                            BillInputs.class,
                            IncomeInputs.class,
                            EnvelopeInputs.class,
                            DebtInputs.class,
                            GoalInputs.class,
                            UnplannedInputs.class)
                    .because(
                            "the live load is the only honest plan, and the overlay is the only"
                                    + " code that changes one");

    @ArchTest
    static final ArchRule only_the_planner_service_changes_a_plan_input =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("com.budgetowl.planner.service..")
                    .should()
                    .callMethodWhere(changesAnInput())
                    .because(
                            "an input with other rows in it is a scenario, and a live reader that"
                                    + " built one would show scenario data as the real plan");

    @ArchTest
    static final ArchRule the_overlay_never_mutates_or_builds_a_domain_type =
            noClasses()
                    .that()
                    .haveNameMatching("com\\.budgetowl\\.planner\\.service\\.ScenarioOverlay.*")
                    .should()
                    .callMethodWhere(mutatesADomainType())
                    .orShould()
                    .callConstructorWhere(buildsADomainType())
                    .because(
                            "the overlay reads domain objects and returns new records; a void call"
                                    + " (a rename, a commit, a setter) or a factory on an entity is"
                                    + " how a scenario value would reach a live row (ADR-0061)");

    /**
     * A void method, or a static {@code of} factory, on anything in a {@code ..domain..} package.
     */
    private static DescribedPredicate<JavaMethodCall> mutatesADomainType() {
        return DescribedPredicate.describe(
                "mutates or builds a domain type",
                call ->
                        call.getTargetOwner().getPackageName().contains(".domain")
                                && (call.getTarget().getRawReturnType().getName().equals("void")
                                        || call.getName().equals("of")));
    }

    private static DescribedPredicate<JavaConstructorCall> buildsADomainType() {
        return DescribedPredicate.describe(
                "builds a domain type",
                call -> call.getTargetOwner().getPackageName().contains(".domain"));
    }

    private static DescribedPredicate<JavaMethodCall> changesAnInput() {
        return DescribedPredicate.describe(
                "changes a plan input",
                call ->
                        (call.getName().equals("with") || call.getName().equals("withPlan"))
                                && call.getTargetOwner().getSimpleName().endsWith("Inputs"));
    }
}
