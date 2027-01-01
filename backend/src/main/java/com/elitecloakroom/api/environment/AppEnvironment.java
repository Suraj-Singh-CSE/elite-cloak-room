package com.elitecloakroom.api.environment;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Where the API runs, from {@code app.environment} ({@code APP_ENVIRONMENT}). Some settings are
 * allowed in one place only: see {@link Deployment}.
 */
public enum AppEnvironment {
    /** Your own computer and the tests. */
    DEVELOPMENT,
    /** The test server: Razorpay test mode, OTP codes in the log, test data only. */
    STAGING,
    /** The live service. */
    PRODUCTION;

    /**
     * The name as written in the setting: {@code development}, {@code staging} or {@code
     * production}.
     */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The allowed names, for messages: "development, staging or production". */
    static String names() {
        String[] ids = Arrays.stream(values()).map(AppEnvironment::id).toArray(String[]::new);
        return Arrays.stream(ids, 0, ids.length - 1).collect(Collectors.joining(", "))
                + " or "
                + ids[ids.length - 1];
    }

    /** Exactly one of the names, in lower case; anything else is empty. */
    static Optional<AppEnvironment> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String name = text.strip();
        return Arrays.stream(values()).filter(value -> value.id().equals(name)).findFirst();
    }
}
