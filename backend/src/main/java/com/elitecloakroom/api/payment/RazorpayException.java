package com.elitecloakroom.api.payment;

/**
 * A call to Razorpay failed: no answer in time, an error status, or an answer that is not what was
 * asked for. The message names the operation and the status only, never the body of the answer or a
 * key.
 */
public class RazorpayException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;

    RazorpayException(String operation, int status) {
        super("Razorpay " + operation + " failed with status " + status);
        this.status = status;
    }

    RazorpayException(String operation, String problem) {
        super("Razorpay " + operation + " failed: " + problem);
        this.status = 0;
    }

    /** The HTTP status of Razorpay, or 0 without an answer. */
    public int status() {
        return status;
    }
}
