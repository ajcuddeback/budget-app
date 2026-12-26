package com.budgetowl.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.MoneyMovements;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transfer.service.TransferService;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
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
 * <p><b>The rule.</b> Every {@code @Transactional} method that writes the ledger, a transfer, a
 * debt payment or a bill occurrence must be named in {@link MoneyMovements}: either by a row of the
 * matrix, which states what every consumer sees, or in its short list of writes that move no money,
 * each with its reason. A new path fails the build until somebody writes down what it does to every
 * consumer. That is the failure #176 was about: each consequence was wired into each entry point by
 * hand, and a new entry point had to remember a list nobody had written down.
 *
 * <p><b>What "writes" means.</b> The method, or a method of its own class it calls (a private
 * helper), calls one of: a {@code save}, {@code delete} or {@code @Modifying} method of {@link
 * TransactionRepository}, {@link DebtPaymentRepository} or {@link BillOccurrenceRepository}; or
 * {@link TransferService}'s {@code create} or {@code pair}. Read-only transactions are not writers.
 * A method reached only through another class's writer is covered by that writer's name, so the
 * list names the place each write is decided, not every caller of it.
 *
 * <p>The catalogue is also checked the other way: a name that no longer writes (renamed, moved,
 * deleted) fails too, so the list cannot quietly rot into names that protect nothing (the ArchUnit
 * gotcha in docs/memory/gotchas.md).
 */
class MoneyMovementCoverageTest {

    private static final Set<String> SINK_OWNERS =
            Set.of(
                    TransactionRepository.class.getName(),
                    DebtPaymentRepository.class.getName(),
                    BillOccurrenceRepository.class.getName());

    private static final Set<String> TRANSFER_WRITES = Set.of("create", "pair");

    private static Set<String> writers;

    @BeforeAll
    static void findTheWriters() {
        JavaClasses classes =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("com.budgetowl");
        writers = new TreeSet<>();
        for (JavaClass owner : classes) {
            if (!owner.getPackageName().endsWith(".service")) {
                continue;
            }
            Set<JavaCodeUnit> reaching = reachingASink(owner);
            for (JavaMethod method : owner.getMethods()) {
                if (reaching.contains(method) && isEntryTransaction(owner, method)) {
                    writers.add(MoneyMovements.nameOf(owner.getSimpleName(), method.getName()));
                }
                if (isListener(method) && writesAnywhere(method, new HashSet<>(), 0)) {
                    writers.add(MoneyMovements.nameOf(owner.getSimpleName(), method.getName()));
                }
            }
        }
    }

    /** Depth a listener's writes are followed to, across classes: deeper than any path today. */
    private static final int MAXIMUM_DEPTH = 8;

    /** Whether the unit reaches a sink through any class's methods. */
    private static boolean writesAnywhere(JavaCodeUnit unit, Set<JavaCodeUnit> seen, int depth) {
        if (depth > MAXIMUM_DEPTH || !seen.add(unit)) {
            return false;
        }
        for (JavaMethodCall call : unit.getMethodCallsFromSelf()) {
            if (sink(call)) {
                return true;
            }
            if (!call.getTargetOwner().getPackageName().startsWith("com.budgetowl")) {
                continue;
            }
            JavaCodeUnit target = call.getTarget().resolveMember().orElse(null);
            if (target != null && writesAnywhere(target, seen, depth + 1)) {
                return true;
            }
        }
        return false;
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
                        "a @Transactional path writes transactions, transfers, debt payments or"
                                + " bill occurrences without a row in MoneyMovementMatrixIT. Add"
                                + " a MoneyAction stating every consumer (unchanged() included),"
                                + " or, for a write that moves no money, a line in"
                                + " MoneyMovements.NOT_MONEY with its reason")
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

    /** The class's own methods that call a sink, directly or through another of its methods. */
    private static Set<JavaCodeUnit> reachingASink(JavaClass owner) {
        Set<JavaCodeUnit> reaching = new HashSet<>();
        for (JavaCodeUnit unit : owner.getCodeUnits()) {
            if (unit.getMethodCallsFromSelf().stream().anyMatch(MoneyMovementCoverageTest::sink)) {
                reaching.add(unit);
            }
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (JavaCodeUnit unit : owner.getCodeUnits()) {
                if (reaching.contains(unit)) {
                    continue;
                }
                for (JavaMethodCall call : unit.getMethodCallsFromSelf()) {
                    if (call.getTargetOwner().equals(owner)
                            && call.getTarget()
                                    .resolveMember()
                                    .filter(reaching::contains)
                                    .isPresent()) {
                        reaching.add(unit);
                        grew = true;
                        break;
                    }
                }
            }
        }
        return reaching;
    }

    private static boolean sink(JavaMethodCall call) {
        String target = call.getTargetOwner().getName();
        String name = call.getName();
        if (target.equals(TransferService.class.getName())) {
            return TRANSFER_WRITES.contains(name);
        }
        if (!SINK_OWNERS.contains(target)) {
            return false;
        }
        if (name.startsWith("save") || name.startsWith("delete")) {
            return true;
        }
        return call.getTarget()
                .resolveMember()
                .filter(member -> member.isAnnotatedWith(Modifying.class))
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
