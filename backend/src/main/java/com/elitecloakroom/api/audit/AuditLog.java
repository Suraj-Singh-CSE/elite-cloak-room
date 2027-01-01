package com.elitecloakroom.api.audit;

import com.elitecloakroom.api.web.ClientText;
import java.net.InetAddress;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes audit events. The detail is for facts such as a reason or a session ID, never for secrets:
 * names that sound like a password, an OTP, a token or a key are refused, and so are long texts and
 * values of other kinds. A refused detail is a mistake in the code, so it throws {@link
 * IllegalArgumentException} instead of storing less.
 */
@Service
public class AuditLog {

    static final int MAX_ENTRIES = 10;
    static final int MAX_TEXT = 200;

    private static final Pattern KEY = Pattern.compile("[a-z][a-zA-Z0-9]{0,39}");

    /** Refused anywhere in a key, in any case: {@code refreshToken}, {@code newpassword}. */
    private static final Set<String> SECRET_PARTS =
            Set.of(
                    "password",
                    "passwd",
                    "secret",
                    "token",
                    "credential",
                    "authorization",
                    "cookie");

    /** Refused as a whole word of a camelCase key: {@code otp}, {@code otpCode}, {@code apiKey}. */
    private static final Set<String> SECRET_WORDS = Set.of("otp", "code", "pin", "hash", "key");

    private static final Pattern WORD_START = Pattern.compile("(?=[A-Z])");

    private final AuditEventRepository events;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    AuditLog(AuditEventRepository events, Clock clock, JsonMapper jsonMapper) {
        this.events = events;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Stores one event at the current time of the clock. It joins the transaction of the caller, so
     * it disappears if that transaction is rolled back: to record a failure, call it after the
     * rollback, outside the failed transaction.
     *
     * @param userId the account concerned, or {@code null} if unknown
     * @param ip the address of the client, or {@code null}
     * @param userAgent the User-Agent header, or {@code null}; it is cleaned and cut here
     * @param detail at most {@value #MAX_ENTRIES} entries; values are text (at most {@value
     *     #MAX_TEXT} characters), whole numbers, booleans, UUIDs or enum constants
     */
    @Transactional
    public AuditEvent record(
            AuditEventType type,
            UUID userId,
            InetAddress ip,
            String userAgent,
            Map<String, ?> detail) {
        Objects.requireNonNull(type, "type");
        String json = jsonMapper.writeValueAsString(checked(detail));
        return events.save(
                new AuditEvent(
                        type, userId, ip, ClientText.userAgent(userAgent), json, clock.instant()));
    }

    /** Stores an event without a client address or detail, such as one made by the server. */
    @Transactional
    public AuditEvent record(AuditEventType type, UUID userId) {
        return record(type, userId, null, null, Map.of());
    }

    private static Map<String, Object> checked(Map<String, ?> detail) {
        Objects.requireNonNull(detail, "detail");
        if (detail.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("An audit detail has at most 10 entries");
        }
        Map<String, Object> checked = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : detail.entrySet()) {
            String key = entry.getKey();
            checked.put(checkedKey(key), checkedValue(key, entry.getValue()));
        }
        return checked;
    }

    private static String checkedKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "An audit detail key must be a short camelCase name");
        }
        String lower = key.toLowerCase(Locale.ROOT);
        boolean secret = SECRET_PARTS.stream().anyMatch(lower::contains);
        for (String word : WORD_START.split(key)) {
            secret |= SECRET_WORDS.contains(word.toLowerCase(Locale.ROOT));
        }
        if (secret) {
            // The key is a name chosen in the code, not a value, so it may be in the message.
            throw new IllegalArgumentException("An audit detail must not contain secrets: " + key);
        }
        return key;
    }

    private static Object checkedValue(String key, Object value) {
        return switch (value) {
            case null -> throw new IllegalArgumentException("Audit detail " + key + " is null");
            case Boolean bool -> bool;
            case Integer number -> number;
            case Long number -> number;
            case UUID uuid -> uuid.toString();
            case Enum<?> constant -> constant.name();
            case String text -> {
                if (text.length() > MAX_TEXT) {
                    throw new IllegalArgumentException("Audit detail " + key + " is too long");
                }
                yield text;
            }
            default ->
                    throw new IllegalArgumentException(
                            "Audit detail " + key + " must be text, a number, a boolean or a UUID");
        };
    }
}
