package com.budgetowl.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.MoneyMovements;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.income.domain.IncomeReceipt;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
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
                    ImportLedgerRepository.class.getName());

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
                    IncomeReceipt.class.getName());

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
        for (JavaClass owner : classes) {
            if (!owner.getPackageName().endsWith(".service")) {
                continue;
            }
            for (JavaMethod method : owner.getMethods()) {
                boolean path = isEntryTransaction(owner, method) || isListener(method);
                if (path && reaches(method, new java.util.HashSet<>(), 0)) {
                    found.add(nameOf(owner, method));
                }
            }
        }
        return found;
    }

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

    /** Method calls and method references alike: {@code forEach(this::save)} is a call. */
    private static List<JavaCodeUnitAccess<?>> callsFrom(JavaCodeUnit unit) {
        List<JavaCodeUnitAccess<?>> calls = new ArrayList<>(unit.getMethodCallsFromSelf());
        calls.addAll(unit.getMethodReferencesFromSelf());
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
