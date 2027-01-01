package com.elitecloakroom.api.otp;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/** The code could not be delivered. The client gets 503; the reason goes to the log only. */
public class OtpDeliveryException extends ErrorResponseException {

    private static final long serialVersionUID = 1L;

    public OtpDeliveryException(String reason) {
        super(HttpStatus.SERVICE_UNAVAILABLE, new IllegalStateException(reason));
    }

    public OtpDeliveryException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause);
    }
}
