package com.telemetry.networkmonitor.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validator for {@link FiniteNumber} checking {@link Double#isFinite(double)}.
 */
public class FiniteNumberValidator implements ConstraintValidator<FiniteNumber, Double> {

    @Override
    public boolean isValid(Double value, ConstraintValidatorContext context) {
        return value == null || Double.isFinite(value);
    }
}
