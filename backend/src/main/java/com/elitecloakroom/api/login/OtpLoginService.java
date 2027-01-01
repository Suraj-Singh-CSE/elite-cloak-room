package com.elitecloakroom.api.login;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.LoginMethod;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.login.LoginRefusedException.Kind;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpRequestResult;
import com.elitecloakroom.api.otp.OtpService;
import com.elitecloakroom.api.otp.OtpVerifyResult;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Login with a code sent to the phone. Neither answer reveals whether the phone has an account:
 *
 * <ul>
 *   <li>A code is sent only to the phone of an {@code ACTIVE} account. For any other phone {@link
 *       OtpService#requestWithoutSending} takes the same limits and cooldown and gives the same
 *       answer, without a message.
 *   <li>Every code is checked by {@link OtpService#verify}, also for a phone without an account
 *       (which has no code), so the limits, the audit row and the answer are the same. A wrong,
 *       expired or used-up code and a phone without an active account get one answer, {@link
 *       Kind#OTP_INVALID}.
 * </ul>
 *
 * <p>OTP login works while password login is in its cool-down ({@code locked_until}): it is the way
 * out, and it sets the count of wrong passwords back.
 */
@Service
public class OtpLoginService {

    private static final Logger log = LoggerFactory.getLogger(OtpLoginService.class);

    private final UserAccountRepository users;
    private final OtpService otpService;
    private final LoginAttempts attempts;
    private final SessionService sessions;
    private final AuditLog auditLog;
    private final Clock clock;

    OtpLoginService(
            UserAccountRepository users,
            OtpService otpService,
            LoginAttempts attempts,
            SessionService sessions,
            AuditLog auditLog,
            Clock clock) {
        this.users = users;
        this.otpService = otpService;
        this.attempts = attempts;
        this.sessions = sessions;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /**
     * Sends a login code if the phone has an active account, and answers the same either way.
     *
     * @throws LoginRefusedException {@code OTP_COOLDOWN} or {@code RATE_LIMITED}
     */
    public OtpRequestResult request(PhoneNumber phone, InetAddress ip) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(ip, "ip");
        boolean canLogIn = users.findByPhone(phone.e164()).filter(this::isActive).isPresent();
        OtpRequestResult result =
                canLogIn
                        ? otpService.request(phone, OtpPurpose.LOGIN, ip)
                        : otpService.requestWithoutSending(phone, OtpPurpose.LOGIN, ip);
        return switch (result.status()) {
            case SENT -> result;
            case COOLDOWN -> throw refused(Kind.OTP_COOLDOWN, result.retryAfter());
            case LIMITED -> throw refused(Kind.RATE_LIMITED, result.retryAfter());
        };
    }

    /**
     * Checks a login code and starts a login.
     *
     * @throws LoginRefusedException {@code OTP_INVALID} or {@code RATE_LIMITED}
     */
    public IssuedTokens verify(PhoneNumber phone, String code, String userAgent, InetAddress ip) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(ip, "ip");
        OtpVerifyResult result = otpService.verify(phone, OtpPurpose.LOGIN, code, ip);
        switch (result.status()) {
            case VERIFIED -> {}
            case LIMITED -> throw refused(Kind.RATE_LIMITED, result.retryAfter());
            case WRONG_CODE, NEW_CODE_NEEDED -> {
                log.info("OTP login refused: {}", result.status());
                throw refused(Kind.OTP_INVALID, Duration.ZERO);
            }
        }
        // A code is sent only to an active account, but the account may have changed since.
        Optional<UserAccount> found = users.findByPhone(phone.e164());
        if (found.isEmpty() || !isActive(found.get())) {
            auditLog.record(
                    AuditEventType.LOGIN_FAILED,
                    found.map(UserAccount::getId).orElse(null),
                    ip,
                    userAgent,
                    Map.of(
                            "method",
                            LoginMethod.OTP,
                            "reason",
                            found.isEmpty() ? "UNKNOWN_ACCOUNT" : "NOT_ACTIVE"));
            log.info("OTP login refused: the account cannot log in");
            throw refused(Kind.OTP_INVALID, Duration.ZERO);
        }
        UserAccount user = found.get();
        attempts.resetAfterOtp(user.getId(), clock.instant());
        return sessions.create(user, userAgent, ip, LoginMethod.OTP);
    }

    /** {@code locked_until} does not count: OTP login is the way out of it. */
    private boolean isActive(UserAccount user) {
        return user.getStatus() == UserStatus.ACTIVE;
    }

    private static LoginRefusedException refused(Kind kind, Duration retryAfter) {
        return new LoginRefusedException(kind, PasswordLoginService.roundUp(retryAfter));
    }
}
