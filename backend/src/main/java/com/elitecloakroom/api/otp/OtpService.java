package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.ratelimit.RateLimit;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.secret.Pepper;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.web.ClientIp;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * One-time codes of 6 digits, sent by SMS, for sign-up, login, a new password and a new phone.
 *
 * <ul>
 *   <li>A code comes from {@link SecureRandom}; all million values are equally likely.
 *   <li>Redis stores only its HMAC with the server secret, bound to the phone and the purpose, with
 *       an expiry of {@code app.otp.valid-for} (5 minutes). No code is ever stored, logged or
 *       audited as it is. A new code for the same phone and purpose replaces the old one.
 *   <li>A code can be tried {@code app.otp.max-attempts} (5) times. Each try is counted before the
 *       comparison, so parallel guesses cannot get more tries. After the last wrong try the code is
 *       deleted.
 *   <li>A right code is deleted in the same step that accepts it: of two parallel checks with the
 *       right code, one succeeds.
 *   <li>Sending is limited: one code per phone and purpose per {@code resend-cooldown} (30 s), 5
 *       per phone per hour, 10 per phone per day and 20 per client address per hour.
 *   <li>Checking is limited too: 30 checks per client address per hour, for all phones together, so
 *       one address cannot guess the codes of many phones. A refused check counts no try.
 *   <li>{@code OTP_SENT} is written to the audit log before the code is sent: if the audit log
 *       fails, nothing is sent and no code is stored.
 *   <li>If Redis is down, every call fails with 503 ({@link
 *       com.elitecloakroom.api.redis.RedisUnavailableException}). Nothing is sent or accepted.
 *   <li>Staging and development only: for the test numbers of {@code app.otp.test-numbers} ({@link
 *       OtpTestNumbers}) the code is always {@value OtpTestNumbers#FIXED_CODE} and nothing is sent.
 *       Everything else is as for any number, and the audit rows get {@code testNumber: true}.
 * </ul>
 *
 * <p>The service does not know about accounts, so its answers cannot reveal whether a phone has
 * one. The caller decides whether to send a code at all, and must answer the same either way.
 */
@Service
public class OtpService {

    static final int CODE_DIGITS = 6;
    private static final int CODE_VALUES = 1_000_000;
    private static final Pattern CODE = Pattern.compile("[0-9]{6}");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);

    /** KEYS[1]: the code. ARGV: the HMAC, the expiry in ms. Replaces an older code. */
    static final RedisScript<Long> STORE =
            RedisScript.of(
                    """
                    redis.call('DEL', KEYS[1])
                    redis.call('HSET', KEYS[1], 'mac', ARGV[1], 'tries', 0)
                    redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]))
                    return 1
                    """,
                    Long.class);

    /**
     * KEYS[1]: the code. ARGV[1]: the most tries. Counts a try and answers the stored HMAC, or
     * nothing if there is no code or no try left.
     */
    static final RedisScript<String> BEGIN_TRY =
            RedisScript.of(
                    """
                    local mac = redis.call('HGET', KEYS[1], 'mac')
                    if not mac then return false end
                    local tries = redis.call('HINCRBY', KEYS[1], 'tries', 1)
                    if tries > tonumber(ARGV[1]) then
                      redis.call('DEL', KEYS[1])
                      return false
                    end
                    return mac
                    """,
                    String.class);

    /** KEYS[1]: the code. ARGV[1]: its HMAC. Deletes it if it is still that code: 1, else 0. */
    static final RedisScript<Long> USE =
            RedisScript.of(
                    """
                    if redis.call('HGET', KEYS[1], 'mac') == ARGV[1] then
                      return redis.call('DEL', KEYS[1])
                    end
                    return 0
                    """,
                    Long.class);

    /**
     * KEYS[1]: the code. ARGV: its HMAC, the most tries. After a wrong try: the tries left, 0 if
     * that was the last (the code is then deleted), or -1 if the code is gone or was replaced.
     */
    static final RedisScript<Long> WRONG_TRY =
            RedisScript.of(
                    """
                    if redis.call('HGET', KEYS[1], 'mac') ~= ARGV[1] then return -1 end
                    local left = tonumber(ARGV[2]) - tonumber(redis.call('HGET', KEYS[1], 'tries'))
                    if left <= 0 then
                      redis.call('DEL', KEYS[1])
                      return 0
                    end
                    return left
                    """,
                    Long.class);

    private final RedisCommands redis;
    private final RateLimiter rateLimiter;
    private final Pepper pepper;
    private final OtpSender sender;
    private final AuditLog auditLog;
    private final OtpProperties properties;
    private final Set<PhoneNumber> testNumbers;
    private final SecureRandom random = new SecureRandom();

    OtpService(
            RedisCommands redis,
            RateLimiter rateLimiter,
            Pepper pepper,
            OtpSender sender,
            AuditLog auditLog,
            OtpProperties properties) {
        this.redis = redis;
        this.rateLimiter = rateLimiter;
        this.pepper = pepper;
        this.sender = sender;
        this.auditLog = auditLog;
        this.properties = properties;
        // Already checked by Deployment before the API started; parsed again for this service.
        this.testNumbers = OtpTestNumbers.parse(properties.testNumbers());
    }

    /**
     * Sends a new code, unless a limit refuses it.
     *
     * @throws OtpDeliveryException if the code could not be sent; it no longer works then
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public OtpRequestResult request(PhoneNumber phone, OtpPurpose purpose, InetAddress clientIp) {
        OtpRequestResult refused = takeLimits(phone, purpose, clientIp);
        if (refused != null) {
            return refused;
        }

        // First the audit log: if it fails, the request fails before any code exists or is sent,
        // so a client that tries again does not cause more messages than the log shows. The
        // cooldown stays, so a broken database is not hammered. A row may stay for a code whose
        // delivery fails below: it records the attempt.
        boolean test = testNumbers.contains(phone);
        auditLog.record(AuditEventType.OTP_SENT, null, clientIp, null, detail(test, purpose));

        // A test number gets the fixed code, stored as the same HMAC, and no message.
        String code = test ? OtpTestNumbers.FIXED_CODE : newCode();
        String codeKey = redis.key("otp", "code", slot(phone, purpose));
        String mac = codeMac(phone, purpose, code);
        Duration validFor = properties.validFor();
        redis.script(STORE, List.of(codeKey), mac, Long.toString(validFor.toMillis()));
        if (test) {
            return sentResult();
        }
        try {
            sender.send(phone, purpose, code, validFor);
        } catch (RuntimeException failed) {
            redis.script(USE, List.of(codeKey), mac);
            throw failed instanceof OtpDeliveryException delivery
                    ? delivery
                    : new OtpDeliveryException(failed);
        }
        return sentResult();
    }

    /**
     * Takes every limit and the cooldown exactly as {@link #request} does, and answers the same,
     * but makes and sends no code and writes nothing to the audit log. For a phone that must not
     * get a code, such as a sign-up for a number that already has an account, or a login for one
     * without an account: the caller then answers exactly as if a code had been sent, and the
     * limits and the cooldown count for the phone and the address as for a real code, so nobody can
     * tell the two cases apart by asking twice. A real code of the phone is left alone. While no
     * SMS provider is set up it fails with 503, like {@link #request}.
     *
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public OtpRequestResult requestWithoutSending(
            PhoneNumber phone, OtpPurpose purpose, InetAddress clientIp) {
        OtpRequestResult refused = takeLimits(phone, purpose, clientIp);
        if (refused != null) {
            return refused;
        }
        if (sender instanceof DisabledOtpSender && !testNumbers.contains(phone)) {
            // request() answers 503 for every phone while no provider is set up; so does this. A
            // test number needs no provider in either method, so it answers the same in both.
            throw new OtpDeliveryException(
                    "No OTP sender is set up (app.otp.sender is disabled). Configure an SMS"
                            + " provider.");
        }
        return sentResult();
    }

    /**
     * Counts a request for a code against the limit per client address, as {@link #request} does
     * first, when there is no phone to send to: "Forgot password" for an email address without an
     * account. An email address with an account reaches {@link #request} through the phone of the
     * account and counts there; without this, the next request from the same address would show
     * which of the two it was.
     *
     * @return whether the limit allowed it; the caller answers the same either way
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public boolean countRequestWithoutPhone(InetAddress clientIp) {
        Objects.requireNonNull(clientIp, "clientIp");
        return rateLimiter
                .check(
                        "otp-ip-hour",
                        ClientIp.rateLimitSubject(clientIp),
                        properties.perIpPerHour(),
                        HOUR)
                .allowed();
    }

    /**
     * Counts a check of a code against the limit per client address, as {@link #verify} does first,
     * when there is no phone to check: "Forgot password" for an email address without an account.
     * Writes {@code OTP_FAILED} as {@link #verify} does when there is no code.
     *
     * @return {@code LIMITED} or {@code NEW_CODE_NEEDED}, as {@link #verify} would answer
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public OtpVerifyResult verifyWithoutPhone(OtpPurpose purpose, InetAddress clientIp) {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(clientIp, "clientIp");
        RateLimitDecision ip =
                rateLimiter.check(
                        "otp-verify-ip-hour",
                        ClientIp.rateLimitSubject(clientIp),
                        properties.verifyPerIpPerHour(),
                        HOUR);
        if (!ip.allowed()) {
            return new OtpVerifyResult(OtpVerifyResult.Status.LIMITED, 0, ip.retryAfter());
        }
        return failed(null, purpose, clientIp, OtpVerifyResult.Status.NEW_CODE_NEEDED, 0);
    }

    /** The limits and the cooldown of a request: {@code null} if a code may be sent now. */
    private OtpRequestResult takeLimits(
            PhoneNumber phone, OtpPurpose purpose, InetAddress clientIp) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(clientIp, "clientIp");

        RateLimitDecision ip =
                rateLimiter.check(
                        "otp-ip-hour",
                        ClientIp.rateLimitSubject(clientIp),
                        properties.perIpPerHour(),
                        HOUR);
        if (!ip.allowed()) {
            return notSent(OtpRequestResult.Status.LIMITED, ip.retryAfter());
        }

        String slot = slot(phone, purpose);
        String cooldownKey = redis.key("otp", "cooldown", slot);
        Duration cooldown = properties.resendCooldown();
        Boolean free =
                redis.call(
                        () ->
                                redis.template()
                                        .opsForValue()
                                        .setIfAbsent(cooldownKey, "1", cooldown));
        if (!Boolean.TRUE.equals(free)) {
            Long millis =
                    redis.call(
                            () -> redis.template().getExpire(cooldownKey, TimeUnit.MILLISECONDS));
            return notSent(OtpRequestResult.Status.COOLDOWN, roundUp(millis));
        }

        String phoneSubject = "phone:" + phone.e164();
        RateLimitDecision perPhone =
                rateLimiter.check(
                        List.of(
                                new RateLimit(
                                        "otp-phone-hour",
                                        phoneSubject,
                                        properties.perPhonePerHour(),
                                        HOUR),
                                new RateLimit(
                                        "otp-phone-day",
                                        phoneSubject,
                                        properties.perPhonePerDay(),
                                        DAY)));
        if (!perPhone.allowed()) {
            redis.call(() -> redis.template().delete(cooldownKey));
            return notSent(OtpRequestResult.Status.LIMITED, perPhone.retryAfter());
        }
        return null;
    }

    private OtpRequestResult sentResult() {
        return new OtpRequestResult(
                OtpRequestResult.Status.SENT, properties.resendCooldown(), properties.validFor());
    }

    /**
     * Checks a code. A right code is used up at once. Every failure is written to the audit log,
     * without the code and without the phone number.
     *
     * @param code what the person typed; anything but 6 digits counts as a wrong try
     * @param clientIp the address of the client; its checks per hour are limited
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public OtpVerifyResult verify(
            PhoneNumber phone, OtpPurpose purpose, String code, InetAddress clientIp) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(clientIp, "clientIp");

        // Before anything about the code is read, so a refused check neither counts a try nor
        // shows whether a code exists.
        RateLimitDecision ip =
                rateLimiter.check(
                        "otp-verify-ip-hour",
                        ClientIp.rateLimitSubject(clientIp),
                        properties.verifyPerIpPerHour(),
                        HOUR);
        if (!ip.allowed()) {
            return new OtpVerifyResult(OtpVerifyResult.Status.LIMITED, 0, ip.retryAfter());
        }

        String codeKey = redis.key("otp", "code", slot(phone, purpose));
        int maxAttempts = properties.maxAttempts();

        String stored = redis.script(BEGIN_TRY, List.of(codeKey), Integer.toString(maxAttempts));
        if (stored == null) {
            return failed(phone, purpose, clientIp, OtpVerifyResult.Status.NEW_CODE_NEEDED, 0);
        }
        boolean wellFormed = code != null && CODE.matcher(code).matches();
        // Always computed, so a badly formed code takes as long as a wrong one.
        String candidate = codeMac(phone, purpose, wellFormed ? code : "");
        if (Pepper.same(stored, candidate) && wellFormed) {
            Long used = redis.script(USE, List.of(codeKey), stored);
            if (used != null && used == 1L) {
                return new OtpVerifyResult(OtpVerifyResult.Status.VERIFIED, 0, Duration.ZERO);
            }
            // Another check used or replaced the code in the meantime.
            return failed(phone, purpose, clientIp, OtpVerifyResult.Status.NEW_CODE_NEEDED, 0);
        }
        Long left =
                redis.script(WRONG_TRY, List.of(codeKey), stored, Integer.toString(maxAttempts));
        if (left == null || left <= 0) {
            return failed(phone, purpose, clientIp, OtpVerifyResult.Status.NEW_CODE_NEEDED, 0);
        }
        return failed(phone, purpose, clientIp, OtpVerifyResult.Status.WRONG_CODE, left.intValue());
    }

    private OtpVerifyResult failed(
            PhoneNumber phone,
            OtpPurpose purpose,
            InetAddress clientIp,
            OtpVerifyResult.Status status,
            int left) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("purpose", purpose);
        detail.put("reason", status);
        detail.put("attemptsLeft", left);
        if (phone != null && testNumbers.contains(phone)) {
            detail.put("testNumber", true);
        }
        auditLog.record(AuditEventType.OTP_FAILED, null, clientIp, null, detail);
        return new OtpVerifyResult(status, left, Duration.ZERO);
    }

    /** The detail of {@code OTP_SENT}: the purpose, and {@code testNumber} for a test number. */
    private static Map<String, Object> detail(boolean test, OtpPurpose purpose) {
        return test ? Map.of("purpose", purpose, "testNumber", true) : Map.of("purpose", purpose);
    }

    /** The part of the keys that names the phone and the purpose, without revealing the phone. */
    private String slot(PhoneNumber phone, OtpPurpose purpose) {
        return pepper.hmacText(Pepper.Use.OTP, "slot", purpose.name(), phone.e164());
    }

    private String codeMac(PhoneNumber phone, OtpPurpose purpose, String code) {
        return pepper.hmacText(Pepper.Use.OTP, "code", purpose.name(), phone.e164(), code);
    }

    /** 000000 to 999999, each equally likely: {@code nextInt(bound)} has no bias. */
    String newCode() {
        return String.format(Locale.ROOT, "%0" + CODE_DIGITS + "d", random.nextInt(CODE_VALUES));
    }

    private static OtpRequestResult notSent(OtpRequestResult.Status status, Duration retryAfter) {
        return new OtpRequestResult(status, retryAfter, Duration.ZERO);
    }

    /** Whole seconds, at least one: the key may have just expired. */
    private static Duration roundUp(Long millis) {
        long value = millis == null || millis < 0 ? 0 : millis;
        return Duration.ofSeconds(Math.max(1, (value + 999) / 1000));
    }
}
