package com.budgetowl.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The money writes this IT states the consumers of, by their {@code MoneyMovements} guard name
 * ({@code Class#method}, with parameter types when overloaded). {@link
 * MoneyMovements#COVERED_BY_THEIR_OWN_IT} names the IT for each write, and {@code
 * MoneyMovementCoverageTest} checks the IT exists and says so here (#176 review, F2): a name in the
 * table that no test claims fails the build.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface CoversMoneyWrites {

    /** Guard names, as in {@link MoneyMovements#COVERED_BY_THEIR_OWN_IT}'s keys. */
    String[] value();

    /**
     * The classes of those writers, as class literals: the IT references each writer it claims, so
     * a renamed or moved writer breaks this IT's compile (#176 review, follow-up 5f).
     */
    Class<?>[] writers();
}
