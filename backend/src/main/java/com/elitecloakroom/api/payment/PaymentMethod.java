package com.elitecloakroom.api.payment;

/**
 * The kind of method only, for the invoice ("UPI (via Razorpay)", D16). Never the card number, the
 * UPI id or the bank account. The database has the same list in {@code payments_method_check}.
 */
public enum PaymentMethod {
    UPI,
    CARD,
    NETBANKING,
    WALLET,
    EMI,
    PAYLATER,
    OTHER
}
