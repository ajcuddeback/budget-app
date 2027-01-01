package com.budgetowl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.goal.persistence.BillFundRepository;
import com.budgetowl.goal.service.BillFunds;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

/**
 * <b>A bill's fund is reached only through its bill</b> (ADR-0093, save-up-bills.md, "The fund
 * boundary"). A fund is a {@code goals} row with {@code bill_id} set; a goal-id path that could
 * load one would let Goals' actions break the bill's figures, and a figure that summed it would
 * count the bill's share twice.
 *
 * <ul>
 *   <li>Nothing outside the bill package uses {@link BillFunds} or {@link BillFundRepository} (the
 *       facade itself excepted, which is the repository's one caller).
 *   <li>Every JPQL query that names the {@code Goal} entity, outside {@link BillFundRepository},
 *       says {@code billId is null}, or is on the allow-list below with its reason.
 * </ul>
 *
 * <p>{@code @SQLRestriction} on {@code Goal} is not used: it would also hide funds from the
 * transaction-keyed paths that must see them for ownership to hold.
 */
@AnalyzeClasses(packages = "com.budgetowl", importOptions = ImportOption.DoNotIncludeTests.class)
class BillFundBoundaryArchitectureTest {

    /** Queries that name {@code Goal} without {@code billId is null}, on purpose. */
    private static final Map<String, String> ALLOWED =
            Map.of(
                    "CheckInLedgerRepository#goalNames",
                    "names for answers already recorded against goals the check-in offered,"
                            + " which never offers a fund",
                    "GoalContributionRepository#findFunding",
                    "transaction-keyed: the ledger chip shows a fund's set-aside as its bill's"
                            + " (savedFor), never as a goal link",
                    "GoalContributionRepository#isFund",
                    "transaction-keyed: reads the flag so a fund's set-aside keeps its label (N1)",
                    "BillRepository#isSavingUp",
                    "reads the flag so a debt link refuses a saving-up bill (D4)",
                    "AccountRepository#keepsABillFund",
                    "reads the flag so the account a fund is kept in is not deleted (H2)");

    private static final Pattern NAMES_GOAL =
            Pattern.compile(
                    "(?:\\bfrom|\\bjoin|,)\\s+(?:com\\.budgetowl\\.goal\\.domain\\.)?Goal\\s+\\w+");

    @ArchTest
    static final ArchRule only_the_bill_package_reaches_a_fund =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("com.budgetowl.bill..")
                    .and()
                    .doNotBelongToAnyOf(BillFunds.class, BillFundRepository.class)
                    .should()
                    .dependOnClassesThat()
                    .belongToAnyOf(BillFunds.class, BillFundRepository.class)
                    .because(
                            "ADR-0093: a bill's fund is reached only through its bill, so only the"
                                    + " bill package calls the one facade onto it");

    @Test
    void every_query_naming_goal_leaves_funds_out_or_says_why_not() {
        JavaClasses imported =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("com.budgetowl");
        List<String> offenders = new ArrayList<>();
        List<String> allowedSeen = new ArrayList<>();
        for (JavaClass javaClass : imported) {
            if (!javaClass.getPackageName().contains(".persistence")
                    || javaClass.isEquivalentTo(BillFundRepository.class)) {
                continue;
            }
            Class<?> type;
            try {
                type = javaClass.reflect();
            } catch (RuntimeException | LinkageError unloadable) {
                continue;
            }
            for (Method method : type.getDeclaredMethods()) {
                Query query = method.getAnnotation(Query.class);
                if (query == null || query.nativeQuery()) {
                    continue;
                }
                String jpql = query.value();
                if (!NAMES_GOAL.matcher(jpql).find()) {
                    continue;
                }
                String name = type.getSimpleName() + "#" + method.getName();
                if (ALLOWED.containsKey(name)) {
                    allowedSeen.add(name);
                    continue;
                }
                if (!jpql.toLowerCase(Locale.ROOT)
                        .replaceAll("\\s+", " ")
                        .contains("billid is null")) {
                    offenders.add(name);
                }
            }
        }
        assertThat(offenders)
                .as(
                        "JPQL naming Goal must say billId is null, or be allow-listed here with a"
                                + " reason (ADR-0093, N7)")
                .isEmpty();
        // The allow-list cannot rot into names that protect nothing.
        assertThat(allowedSeen).containsExactlyInAnyOrderElementsOf(ALLOWED.keySet());
    }
}
