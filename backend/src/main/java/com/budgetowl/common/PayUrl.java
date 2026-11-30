package com.budgetowl.common;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A web address where a bill or a debt is paid (bills-and-income.md, "Where to pay").
 *
 * <p>Only {@code https}, or {@code http} to a local or private host, with a host and no user
 * information, at most {@value PayUrls#MAX_LENGTH} characters. Parsed by {@link PayUrls}, never
 * matched by prefix, and never fetched. Null is valid: the field is optional.
 */
@Documented
@Constraint(validatedBy = PayUrlValidator.class)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface PayUrl {

    String message() default
            "must be an https:// address, or http:// to a computer on your own network";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
