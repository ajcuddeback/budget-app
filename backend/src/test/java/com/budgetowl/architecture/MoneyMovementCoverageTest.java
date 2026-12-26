package com.budgetowl.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.api.MoneyMovements;
import com.budgetowl.asset.persistence.InvestmentEntryRepository;
import com.budgetowl.asset.persistence.MetalEntryRepository;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.CardPaymentGroupRepository;
import com.budgetowl.card.persistence.CardSettlementAllocationRepository;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.CardPaymentExtraRepository;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtPlannedExtraRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.envelope.domain.EnvelopeEntry;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.goal.domain.GoalContribution;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.income.domain.IncomeReceipt;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transfer.service.TransferService;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.EventListener;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * The guard that keeps {@code MoneyMovementMatrixIT} complete (#176).
 *
 * <p><b>The rule.</b> Every {@code @Transactional} entry method, and every event listener, that
 * writes money must be named in {@link MoneyMovements}: by a row of the matrix, which states what
 * every consumer sees; by its own IT, named with it; or in the short list of writes that move no
 * money, each with its reason. A new path fails the build until somebody writes down what it does
 * to every consumer. That is the failure #176 was about: each consequence was wired into each entry
 * point by hand, and a new entry point had to remember a list nobody had written down.
 *
 * <p><b>What "writes money" means</b> (widened by the phase-1 security review, M5). The method
 * reaches a sink, following calls and method references <em>across classes</em> (a {@code
 * MANDATORY} writer such as {@code AutomaticBillPayment#mark} or {@code
 * TransactionService#recordSpending} is reached through whoever calls it). The sinks:
 *
 * <ul>
 *   <li>a {@code save}, {@code delete} or {@code @Modifying} method of a repository of the ledger,
 *       transfers' legs, debt payments, debts, bill occurrences, paychecks received, goal
 *       contributions, envelope entries and the import ledger (JPQL bulk writes);
 *   <li>a debt's balance anchors ({@link DebtAnchorRepository}'s appends), and the feed move
 *       ({@code BankFeedStore#move}), which write through {@code JdbcTemplate};
 *   <li>a mutator of a money entity changed by dirty checking: a public {@code void} method of
 *       {@link Transaction}, {@link DebtPayment}, {@link BillOccurrence} or {@link IncomeReceipt};
 *   <li>{@link TransferService}'s {@code create} or {@code pair}.
 * </ul>
 *
 * <p>Read-only transactions are not entries, and neither are {@code MANDATORY} ones: their caller
 * is the path. <b>A name carries its parameter types when the method is overloaded</b>, so {@code
 * DebtPaymentService#on(Touching)} and {@code #on(Amended)} are two names.
 *
 * <p>The catalogue is also checked the other way: a name that no longer writes (renamed, moved,
 * deleted) fails too, so the list cannot quietly rot into names that protect nothing (the ArchUnit
 * gotcha in docs/memory/gotchas.md).
 */
class MoneyMovementCoverageTest {

    private static final Set<String> SINK_REPOSITORIES =
            Set.of(
                    TransactionRepository.class.getName(),
                    DebtPaymentRepository.class.getName(),
                    DebtRepository.class.getName(),
                    BillOccurrenceRepository.class.getName(),
                    IncomeReceiptRepository.class.getName(),
                    GoalContributionRepository.class.getName(),
                    EnvelopeEntryRepository.class.getName(),
                    ImportLedgerRepository.class.getName(),
                    // The card's side (#176 review, F2): what a card payment paid, its parts and
                    // allocations, and the planned extras a payment counts toward.
                    CardItemPaymentRepository.class.getName(),
                    CardPaymentGroupRepository.class.getName(),
                    CardSettlementAllocationRepository.class.getName(),
                    CardPaymentExtraRepository.class.getName(),
                    DebtPlannedExtraRepository.class.getName(),
                    // Investments, metals and cash back (#176 phase-2 review, follow-up 5d).
                    InvestmentEntryRepository.class.getName(),
                    InvestmentMoveRepository.class.getName(),
                    MetalEntryRepository.class.getName(),
                    CardCashBackRepository.class.getName());

    /** Writes through {@code JdbcTemplate}, by {@code Class#method}. */
    private static final Set<String> JDBC_SINKS =
            Set.of(
                    "DebtAnchorRepository#append",
                    "DebtAnchorRepository#appendPastStatement",
                    "BankFeedStore#move");

    /** Entities whose changes a flush writes without a {@code save}. */
    private static final Set<String> MONEY_ENTITIES =
            Set.of(
                    Transaction.class.getName(),
                    DebtPayment.class.getName(),
                    BillOccurrence.class.getName(),
                    IncomeReceipt.class.getName(),
                    Debt.class.getName(),
                    GoalContribution.class.getName(),
                    EnvelopeEntry.class.getName());

    private static final Set<String> TRANSFER_WRITES = Set.of("create", "pair");

    /** Depth calls are followed to, across classes: deeper than any path today. */
    private static final int MAXIMUM_DEPTH = 12;

    private static Set<String> writers;

    private static final Map<JavaCodeUnit, Boolean> REACHES = new HashMap<>();

    @BeforeAll
    static void findTheWriters() {
        writers = findWriters("com.budgetowl");
    }

    /** Every entry and listener under {@code root} that writes money, by its guard name. */
    static Set<String> findWriters(String root) {
        JavaClasses classes =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages(root);
        Set<String> found = new TreeSet<>();
        List<JavaMethod> roots = new ArrayList<>();
        List<JavaMethod> loose = new ArrayList<>();
        for (JavaClass owner : classes) {
            boolean service = owner.getPackageName().endsWith(".service");
            for (JavaMethod method : owner.getMethods()) {
                if (method.getModifiers().contains(JavaModifier.SYNTHETIC)) {
                    continue;
                }
                // A programmatic transaction (TransactionTemplate) or a scheduled job is a path of
                // its own wherever it lives (#176 review, F2): BankSyncService#sync, BillAutoMark's
                // per-row work and BankPairService's pairing open theirs by hand. A job is
                // registered on a ThreadPoolTaskScheduler, so the method that schedules it is the
                // path (follow-up 5e).
                boolean path =
                        (service && (isEntryTransaction(owner, method) || isListener(method)))
                                || isScheduled(method)
                                || schedulesAJob(method)
                                || (!method.getModifiers().contains(JavaModifier.PRIVATE)
                                        && opensATransaction(method, new java.util.HashSet<>()));
                if (path) {
                    if (reaches(method, new java.util.HashSet<>(), 0)) {
                        found.add(nameOf(owner, method));
                        roots.add(method);
                    }
                } else if (service
                        && method.getModifiers().contains(JavaModifier.PUBLIC)
                        && !isJoiningTransaction(owner, method)
                        && reaches(method, new java.util.HashSet<>(), 0)) {
                    loose.add(method);
                }
            }
        }
        // A public service method that reaches a sink with no entry around it is a path too
        // (follow-up 5c): a repository save, or a transaction manager used by hand, from a caller
        // with no transaction. One that only an entry, or another such method, calls is that
        // caller's.
        Set<JavaCodeUnit> called = new java.util.HashSet<>();
        for (JavaMethod start : roots) {
            markCalled(start, called, 0);
        }
        for (JavaMethod start : loose) {
            markCalled(start, called, 0);
        }
        for (JavaMethod method : loose) {
            if (!called.contains(method)) {
                found.add(nameOf(method.getOwner(), method));
            }
        }
        return found;
    }

    /** Every unit called from {@code unit}, across classes, but not {@code unit} itself. */
    private static void markCalled(JavaCodeUnit unit, Set<JavaCodeUnit> called, int depth) {
        if (depth > MAXIMUM_DEPTH) {
            return;
        }
        for (JavaCodeUnitAccess<?> call : callsFrom(unit)) {
            if (!call.getTargetOwner().getPackageName().startsWith("com.budgetowl")) {
                continue;
            }
            for (JavaCodeUnit target : resolve(call)) {
                if (called.add(target)) {
                    markCalled(target, called, depth + 1);
                }
            }
        }
    }

    /** {@code MANDATORY}: its caller's transaction is the path, never its own. */
    private static boolean isJoiningTransaction(JavaClass owner, JavaMethod method) {
        if (method.isAnnotatedWith(Transactional.class)) {
            return method.getAnnotationOfType(Transactional.class).propagation()
                    == Propagation.MANDATORY;
        }
        return owner.isAnnotatedWith(Transactional.class)
                && owner.getAnnotationOfType(Transactional.class).propagation()
                        == Propagation.MANDATORY;
    }

    /** It registers a job with Spring's task scheduler: what the job runs is its path. */
    private static boolean schedulesAJob(JavaMethod method) {
        return callsFrom(method).stream()
                .anyMatch(
                        call ->
                                SCHEDULERS.contains(call.getTargetOwner().getName())
                                        && call.getName().startsWith("schedule"));
    }

    private static final Set<String> SCHEDULERS =
            Set.of(
                    "org.springframework.scheduling.TaskScheduler",
                    "org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler");

    /** Spring's {@code @Scheduled}: no caller, so a path of its own. */
    private static boolean isScheduled(JavaMethod method) {
        return method.isAnnotatedWith("org.springframework.scheduling.annotation.Scheduled");
    }

    /**
     * It calls {@code TransactionTemplate#execute} or {@code #executeWithoutResult}, itself or
     * through a method of its own class ({@code BillAutoMark#afterPairing} through its private
     * {@code run}): the non-private method is the path, named as its callers know it.
     */
    private static boolean opensATransaction(JavaCodeUnit unit, Set<JavaCodeUnit> seen) {
        if (!seen.add(unit)) {
            return false;
        }
        for (JavaCodeUnitAccess<?> call : callsFrom(unit)) {
            if (TEMPLATES.contains(call.getTargetOwner().getName())
                    && (call.getName().equals("execute")
                            || call.getName().equals("executeWithoutResult"))) {
                return true;
            }
            if (call.getTargetOwner().equals(unit.getOwner())) {
                for (JavaCodeUnit target : resolve(call)) {
                    if (opensATransaction(target, seen)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static final Set<String> TEMPLATES =
            Set.of(
                    "org.springframework.transaction.support.TransactionTemplate",
                    "org.springframework.transaction.support.TransactionOperations");

    /**
     * {@code Class#method}, or {@code Class#method(Type, …)} with the parameters' simple names when
     * the class declares more than one method of that name.
     */
    static String nameOf(JavaClass owner, JavaMethod method) {
        long sameName =
                owner.getMethods().stream()
                        .filter(other -> other.getName().equals(method.getName()))
                        .filter(other -> !other.getModifiers().contains(JavaModifier.SYNTHETIC))
                        .filter(other -> !other.getModifiers().contains(JavaModifier.BRIDGE))
                        .count();
        if (sameName <= 1) {
            return MoneyMovements.nameOf(owner.getSimpleName(), method.getName());
        }
        String parameters =
                method.getRawParameterTypes().stream()
                        .map(MoneyMovementCoverageTest::simpleName)
                        .collect(Collectors.joining(", "));
        return MoneyMovements.nameOf(
                owner.getSimpleName(), method.getName() + "(" + parameters + ")");
    }

    /** A nested type by its own name: {@code LedgerRowChange.Amended} is {@code Amended}. */
    private static String simpleName(JavaClass type) {
        String name = type.getSimpleName();
        return name.isEmpty() ? type.getName() : name;
    }

    /** Whether the unit reaches a sink through any class's methods or method references. */
    private static boolean reaches(JavaCodeUnit unit, Set<JavaCodeUnit> seen, int depth) {
        Boolean known = REACHES.get(unit);
        if (known != null) {
            return known;
        }
        if (depth > MAXIMUM_DEPTH || !seen.add(unit)) {
            return false;
        }
        boolean found = false;
        for (JavaCodeUnitAccess<?> call : callsFrom(unit)) {
            if (sink(call)) {
                found = true;
                break;
            }
            if (!call.getTargetOwner().getPackageName().startsWith("com.budgetowl")) {
                continue;
            }
            for (JavaCodeUnit target : resolve(call)) {
                if (reaches(target, seen, depth + 1)) {
                    found = true;
                    break;
                }
            }
            if (found) {
                break;
            }
        }
        if (found || depth == 0) {
            // A "no" deeper down may be a cycle cut short, so only a "yes" or a root is cached.
            REACHES.put(unit, found);
        }
        return found;
    }

    /**
     * Method calls and method references alike: {@code forEach(this::save)} is a call. So is what a
     * lambda written in the unit calls ({@code own.execute(status -> repository.save(row))}): javac
     * compiles it to a synthetic {@code lambda$<unit>$<n>} of the same class, which is followed as
     * part of the unit (F2).
     */
    private static List<JavaCodeUnitAccess<?>> callsFrom(JavaCodeUnit unit) {
        List<JavaCodeUnitAccess<?>> calls = new ArrayList<>(unit.getMethodCallsFromSelf());
        calls.addAll(unit.getMethodReferencesFromSelf());
        if (!unit.getName().startsWith("lambda$")) {
            String prefix = "lambda$" + unit.getName() + "$";
            for (JavaMethod lambda : unit.getOwner().getMethods()) {
                if (lambda.getName().startsWith(prefix)) {
                    calls.addAll(lambda.getMethodCallsFromSelf());
                    calls.addAll(lambda.getMethodReferencesFromSelf());
                }
            }
        }
        return calls;
    }

    /**
     * What a call can land on: the declared member, or for an interface or an abstract method every
     * implementation the import holds (a listener seam such as {@code OwnedChargeDeletion}).
     */
    private static List<JavaCodeUnit> resolve(JavaCodeUnitAccess<?> call) {
        AccessTarget.CodeUnitAccessTarget target =
                (AccessTarget.CodeUnitAccessTarget) call.getTarget();
        List<JavaCodeUnit> found = new ArrayList<>();
        Optional<? extends JavaCodeUnit> member = target.resolveMember();
        member.ifPresent(found::add);
        JavaClass owner = call.getTargetOwner();
        boolean abstractTarget =
                owner.isInterface()
                        || member.map(m -> m.getModifiers().contains(JavaModifier.ABSTRACT))
                                .orElse(false);
        if (abstractTarget) {
            for (JavaClass implementation : owner.getAllSubclasses()) {
                implementation.getMethods().stream()
                        .filter(method -> method.getName().equals(call.getName()))
                        .filter(
                                method ->
                                        method.getRawParameterTypes()
                                                .equals(target.getRawParameterTypes()))
                        .forEach(found::add);
            }
        }
        return found;
    }

    /** An automation: it runs because something else happened, so it is a path of its own. */
    private static boolean isListener(JavaMethod method) {
        return method.isAnnotatedWith(TransactionalEventListener.class)
                || method.isAnnotatedWith(EventListener.class);
    }

    @Test
    void every_transactional_money_write_is_named_in_the_matrix() {
        Set<String> unnamed = new TreeSet<>(writers);
        unnamed.removeAll(MoneyMovements.named());

        assertThat(unnamed)
                .as(
                        "a @Transactional path writes money without a row in"
                                + " MoneyMovementMatrixIT. Add a MoneyAction stating every"
                                + " consumer (unchanged() included), name the IT that states"
                                + " them in MoneyMovements.COVERED_BY_THEIR_OWN_IT, or, for a"
                                + " write that moves no money, a line in MoneyMovements.NOT_MONEY"
                                + " with its reason")
                .isEmpty();
    }

    @Test
    void every_name_in_the_matrix_is_still_a_money_write() {
        Set<String> stale = new TreeSet<>(MoneyMovements.named());
        stale.removeAll(writers);

        assertThat(stale)
                .as("named in MoneyMovements, but no longer a @Transactional write: remove it")
                .isEmpty();
    }

    /**
     * Every {@code JdbcTemplate} write (follow-up 5a), by the method it is written in: one of the
     * money sinks the guard follows ({@link #JDBC_SINKS}), or a write that moves no money, with why
     * ({@link MoneyMovements#JDBC_NOT_MONEY}). A new one fails the build until someone says which.
     */
    @Test
    void every_jdbc_write_is_a_money_sink_or_says_why_it_is_not() {
        JavaClasses classes =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("com.budgetowl");
        Set<String> writes = new TreeSet<>();
        for (JavaClass owner : classes) {
            for (JavaMethod method : owner.getMethods()) {
                boolean jdbc =
                        method.getMethodCallsFromSelf().stream()
                                .anyMatch(
                                        call ->
                                                JDBC_TEMPLATES.contains(
                                                                call.getTargetOwner().getName())
                                                        && JDBC_WRITES.contains(call.getName()));
                if (jdbc) {
                    writes.add(
                            MoneyMovements.nameOf(
                                    owner.getSimpleName(), enclosingName(method.getName())));
                }
            }
        }
        Set<String> unnamed = new TreeSet<>(writes);
        unnamed.removeAll(JDBC_SINKS);
        unnamed.removeAll(MoneyMovements.JDBC_NOT_MONEY.keySet());
        Set<String> stale = new TreeSet<>(MoneyMovements.JDBC_NOT_MONEY.keySet());
        stale.removeAll(writes);

        assertThat(unnamed)
                .as(
                        "a JdbcTemplate write the guard does not follow: add it to JDBC_SINKS when"
                                + " it moves money, else to MoneyMovements.JDBC_NOT_MONEY with why")
                .isEmpty();
        assertThat(stale).as("named in JDBC_NOT_MONEY, but no longer a JDBC write").isEmpty();
    }

    /** {@code lambda$move$3} is written in {@code move}. */
    private static String enclosingName(String name) {
        if (name.startsWith("lambda$")) {
            String rest = name.substring("lambda$".length());
            int end = rest.indexOf('$');
            return end < 0 ? rest : rest.substring(0, end);
        }
        return name;
    }

    private static final Set<String> JDBC_TEMPLATES =
            Set.of(
                    "org.springframework.jdbc.core.JdbcTemplate",
                    "org.springframework.jdbc.core.JdbcOperations",
                    "org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate",
                    "org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations",
                    "org.springframework.jdbc.core.simple.JdbcClient");

    private static final Set<String> JDBC_WRITES = Set.of("update", "batchUpdate");

    @Test
    void every_it_named_for_a_write_exists_and_claims_it() throws ClassNotFoundException {
        JavaClasses tests =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
                        .importPackages("com.budgetowl");
        Map<String, String> bySimpleName = new HashMap<>();
        for (JavaClass test : tests) {
            bySimpleName.put(test.getSimpleName(), test.getName());
        }
        java.util.regex.Pattern itName =
                java.util.regex.Pattern.compile("\\b([A-Z][A-Za-z0-9]*IT)\\b");
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, String> entry : MoneyMovements.COVERED_BY_THEIR_OWN_IT.entrySet()) {
            java.util.regex.Matcher found = itName.matcher(entry.getValue());
            boolean any = false;
            while (found.find()) {
                any = true;
                String name = found.group(1);
                String type = bySimpleName.get(name);
                if (type == null) {
                    problems.add(entry.getKey() + " names " + name + ", which does not exist");
                    continue;
                }
                CoversMoneyWrites claims =
                        Class.forName(type).getAnnotation(CoversMoneyWrites.class);
                if (claims == null || !List.of(claims.value()).contains(entry.getKey())) {
                    problems.add(
                            name + " does not claim " + entry.getKey() + " (@CoversMoneyWrites)");
                    continue;
                }
                // A claim must reference the writer's class itself, so a rename or a move breaks
                // the IT's compile rather than leaving a name that protects nothing (5f).
                String writer = entry.getKey().substring(0, entry.getKey().indexOf('#'));
                if (java.util.Arrays.stream(claims.writers())
                        .noneMatch(
                                one ->
                                        one.getSimpleName().equals(writer)
                                                || java.util.Arrays.stream(one.getDeclaredClasses())
                                                        .anyMatch(
                                                                nested ->
                                                                        nested.getSimpleName()
                                                                                .equals(writer)))) {
                    problems.add(name + " claims " + entry.getKey() + " without naming " + writer);
                }
            }
            if (!any) {
                problems.add(entry.getKey() + " names no IT");
            }
        }

        assertThat(problems)
                .as(
                        "every write MoneyMovements.COVERED_BY_THEIR_OWN_IT names an IT for is"
                                + " claimed by that IT's @CoversMoneyWrites")
                .isEmpty();
    }

    private static boolean sink(JavaCodeUnitAccess<?> call) {
        JavaClass owner = call.getTargetOwner();
        String target = owner.getName();
        String name = call.getName();
        if (target.equals(TransferService.class.getName())) {
            return TRANSFER_WRITES.contains(name);
        }
        if (JDBC_SINKS.contains(MoneyMovements.nameOf(owner.getSimpleName(), name))) {
            return true;
        }
        if (MONEY_ENTITIES.contains(target)) {
            return isMutator(call);
        }
        if (!SINK_REPOSITORIES.contains(target)) {
            return false;
        }
        if (name.startsWith("save") || name.startsWith("delete")) {
            return true;
        }
        return ((AccessTarget.CodeUnitAccessTarget) call.getTarget())
                .resolveMember()
                .filter(member -> member.isAnnotatedWith(Modifying.class))
                .isPresent();
    }

    /** A public method of a money entity that returns nothing: it changes the row. */
    private static boolean isMutator(JavaCodeUnitAccess<?> call) {
        return ((AccessTarget.CodeUnitAccessTarget) call.getTarget())
                .resolveMember()
                .filter(member -> member instanceof JavaMethod)
                .map(JavaMethod.class::cast)
                .filter(method -> method.getModifiers().contains(JavaModifier.PUBLIC))
                .filter(method -> !method.getModifiers().contains(JavaModifier.STATIC))
                .filter(method -> method.getRawReturnType().getName().equals("void"))
                .isPresent();
    }

    /**
     * A method that starts a writing transaction of its own: never a read-only one, and never one
     * that only joins its caller's ({@code MANDATORY}), whose caller is the path.
     */
    private static boolean isEntryTransaction(JavaClass owner, JavaMethod method) {
        if (method.isAnnotatedWith(Transactional.class)) {
            Transactional declared = method.getAnnotationOfType(Transactional.class);
            return !declared.readOnly() && declared.propagation() != Propagation.MANDATORY;
        }
        return method.getModifiers().contains(JavaModifier.PUBLIC)
                && owner.isAnnotatedWith(Transactional.class)
                && !owner.getAnnotationOfType(Transactional.class).readOnly();
    }
}
