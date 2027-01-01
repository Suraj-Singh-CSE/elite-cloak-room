package com.elitecloakroom.api.pricing;

import java.util.Objects;

/**
 * A choice that cannot be priced. The message names the rule only, never a value the student sent.
 */
public class PricingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final PricingFailure failure;

    PricingException(PricingFailure failure) {
        super("The booking cannot be priced: " + Objects.requireNonNull(failure, "failure"));
        this.failure = failure;
    }

    public PricingFailure getFailure() {
        return failure;
    }
}
