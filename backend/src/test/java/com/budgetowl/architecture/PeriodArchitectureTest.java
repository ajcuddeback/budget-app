package com.budgetowl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.Locale;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** What keeps the month's unplanned-spending figure one definition that only reads (ADR-0064). */
@AnalyzeClasses(packages = "com.budgetowl", importOptions = ImportOption.DoNotIncludeTests.class)
class PeriodArchitectureTest {

    @ArchTest
    static final ArchRule the_period_ledger_repository_only_selects =
            methods()
                    .that()
                    .areDeclaredIn(PeriodLedgerRepository.class)
                    .should()
                    .notBeAnnotatedWith(Modifying.class)
                    .andShould(beASelectQuery())
                    .because("the figure reads the ledger and never writes it");

    @ArchTest
    static final ArchRule only_the_period_package_reads_the_period_ledger =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("com.budgetowl.period..")
                    .should()
                    .dependOnClassesThat()
                    .areAssignableTo(PeriodLedgerRepository.class)
                    .because(
                            "unplanned spending has one definition, and the check-in reaches it"
                                    + " through the period package's service rather than re-reading"
                                    + " the ledger its own way");

    private static ArchCondition<JavaMethod> beASelectQuery() {
        return new ArchCondition<>("be a @Query whose text is a select") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                Query query = method.reflect().getAnnotation(Query.class);
                boolean select =
                        query != null
                                && query.value()
                                        .strip()
                                        .toLowerCase(Locale.ROOT)
                                        .startsWith("select")
                                && !query.nativeQuery();
                events.add(
                        new SimpleConditionEvent(
                                method, select, method.getFullName() + " is not a JPQL select"));
            }
        };
    }
}
