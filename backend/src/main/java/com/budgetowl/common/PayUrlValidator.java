package com.budgetowl.common;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** {@link PayUrl}: delegates to {@link PayUrls#isAcceptable}. */
public class PayUrlValidator implements ConstraintValidator<PayUrl, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || PayUrls.isAcceptable(value);
    }
}
