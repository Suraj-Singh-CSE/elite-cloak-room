package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.web.ErrorReason;
import java.time.Duration;
import org.springframework.http.HttpStatus;

/**
 * An expected refusal of the payment addresses, with the answer the client gets. The texts are
 * fixed here; none comes from the request or from Razorpay.
 */
final class PaymentException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;
    private final ErrorReason reason;
    private final String detail;
    private final transient Duration retryAfter;

    private PaymentException(
            HttpStatus status, ErrorReason reason, String detail, Duration retryAfter) {
        super(reason == null ? status.name() : reason.key(), null, false, false);
        this.status = status;
        this.reason = reason;
        this.detail = detail;
        this.retryAfter = retryAfter;
    }

    static PaymentException unavailable() {
        return new PaymentException(
                HttpStatus.SERVICE_UNAVAILABLE,
                ErrorReason.PAYMENTS_UNAVAILABLE,
                "Online payment is not available right now.",
                null);
    }

    static PaymentException providerUnavailable() {
        return new PaymentException(
                HttpStatus.SERVICE_UNAVAILABLE,
                ErrorReason.PAYMENT_PROVIDER_UNAVAILABLE,
                "The payment could not be started. Try again in a minute.",
                null);
    }

    /** Another student's booking looks exactly like one that does not exist. */
    static PaymentException bookingNotFound() {
        return new PaymentException(HttpStatus.NOT_FOUND, null, null, null);
    }

    static PaymentException notPayable() {
        return new PaymentException(
                HttpStatus.CONFLICT,
                ErrorReason.BOOKING_NOT_PAYABLE,
                "This booking is not waiting for payment.",
                null);
    }

    static PaymentException quoteExpired() {
        return new PaymentException(
                HttpStatus.CONFLICT,
                ErrorReason.QUOTE_EXPIRED,
                "The price has expired. Check the booking again to get a new price.",
                null);
    }

    static PaymentException inProgress() {
        return new PaymentException(
                HttpStatus.CONFLICT,
                ErrorReason.PAYMENT_IN_PROGRESS,
                "A payment of this booking is already being processed.",
                null);
    }

    static PaymentException notVerified() {
        return new PaymentException(
                HttpStatus.BAD_REQUEST,
                ErrorReason.PAYMENT_NOT_VERIFIED,
                "The payment could not be verified.",
                null);
    }

    /** A webhook with a missing or wrong signature: 400 without any detail of why. */
    static PaymentException webhookRejected() {
        return new PaymentException(HttpStatus.BAD_REQUEST, null, null, null);
    }

    static PaymentException tooManyAttempts(Duration retryAfter) {
        return new PaymentException(
                HttpStatus.TOO_MANY_REQUESTS, ErrorReason.TOO_MANY_ATTEMPTS, null, retryAfter);
    }

    HttpStatus status() {
        return status;
    }

    /** {@code null} for an answer told apart by its status only. */
    ErrorReason reason() {
        return reason;
    }

    /** {@code null} for the text of the status. */
    String detail() {
        return detail;
    }

    /** {@code null} unless 429. */
    Duration retryAfter() {
        return retryAfter;
    }
}
