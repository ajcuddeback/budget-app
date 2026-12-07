package com.budgetowl.idempotency.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller method that records money as retry-safe (ADR-0063).
 *
 * <p>When the request carries an {@code Idempotency-Key} header, {@link IdempotencyInterceptor}
 * runs the handler inside the same database transaction as a claim on that key, and a repeat of the
 * same request is answered with the first response and writes nothing. Without the header the
 * annotation does nothing at all: the method behaves exactly as it did before.
 *
 * <p>Put it on a method that is a {@code POST} or {@code PUT} and that records, moves or removes
 * money (ADR-0045 owners). Not on a read, and not on a method that only changes a plan.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Idempotent {}
