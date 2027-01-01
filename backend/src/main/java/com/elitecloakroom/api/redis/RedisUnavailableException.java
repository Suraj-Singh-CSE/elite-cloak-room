package com.elitecloakroom.api.redis;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/**
 * Redis could not be reached or did not answer in time. Whatever needed it is refused, never
 * allowed without its limit: the client gets 503 and the cause goes to the log only.
 */
public class RedisUnavailableException extends ErrorResponseException {

    private static final long serialVersionUID = 1L;

    public RedisUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause);
    }
}
