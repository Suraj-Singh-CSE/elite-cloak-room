package com.elitecloakroom.api.redis;

/** The Redis connection would be unsafe. The message holds no secret. */
public class InsecureRedisException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    InsecureRedisException(String message) {
        super(message);
    }
}
