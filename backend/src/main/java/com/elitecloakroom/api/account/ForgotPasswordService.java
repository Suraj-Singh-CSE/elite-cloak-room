package com.elitecloakroom.api.account;

import com.elitecloakroom.api.account.ForgotPasswordController.CodeRequested;
import com.elitecloakroom.api.account.ForgotPasswordController.CodeVerified;
import com.elitecloakroom.api.otp.OtpDeliveryException;
import com.elitecloakroom.api.otp.OtpProperties;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpRequestResult;
import com.elitecloakroom.api.otp.OtpService;
import com.elitecloakroom.api.otp.OtpVerifyResult;
import com.elitecloakroom.api.otp.VerifiedPhoneTickets;
import com.elitecloakroom.api.ratelimit.RateLimit;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import com.elitecloakroom.api.web.ClientIp;
import com.elitecloakroom.api.web.MinimumAnswerTime;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * "Forgot password" (B4): ask for a code, check it, set a new password. The answers must not tell
 * whether a number or an email address has an account:
 *
 * <ul>
 *   <li><b>Ask.</b> The limits of this address are checked first, the same for every identifier,
 *       with the numbers of {@code app.otp}: one request per identifier per cooldown (30 s), 5 per
 *       hour and 10 per day, 20 per client address per hour. Only then is the account looked up. A
 *       code is sent only to an {@code ACTIVE} account; either way the answer is the same 202. If
 *       the OTP service refuses or cannot send (its own limits count other purposes too, and the
 *       SMS provider can fail), that is logged and the answer is still 202, because a 429 or 503
 *       that only known numbers can get would reveal them.
 *   <li><b>Check.</b> The limits (30 per client address, 10 per identifier, per hour) come first. A
 *       wrong code, an expired one, none at all and no account get the same 400. A number is always
 *       checked with the OTP service, with or without an account, so the limit of the OTP service
 *       applies to both alike. A right code gives a single-use ticket (10 minutes) of the shared
 *       {@link VerifiedPhoneTickets}, which the reset reads the phone from.
 *   <li><b>Time.</b> Asking and checking take at least {@code app.account.minimum-answer-time}, so
 *       the extra work for a known number (audit row, code, SMS) does not show in the time.
 *   <li><b>Reset.</b> The ticket is read, the rules are checked (a broken rule keeps the ticket),
 *       then the ticket is used up in one step of Redis and the hash stored. Every login ends, the
 *       cool-down after wrong passwords ends, and nobody is logged in: the user logs in with the
 *       new password (design step 4).
 * </ul>
 */
@Service
class ForgotPasswordService {

    private static final Logger log = LoggerFactory.getLogger(ForgotPasswordService.class);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);
    private static final OtpPurpose PURPOSE = OtpPurpose.RESET_PASSWORD;

    private final RateLimiter rateLimiter;
    private final OtpService otpService;
    private final UserAccountRepository users;
    private final VerifiedPhoneTickets tickets;
    private final MinimumAnswerTime minimumAnswerTime;
    private final PasswordPolicy policy;
    private final PasswordHasher hasher;
    private final PasswordStore store;
    private final SecurityAlerts alerts;
    private final OtpProperties otp;
    private final AccountProperties properties;

    ForgotPasswordService(
            RateLimiter rateLimiter,
            OtpService otpService,
            UserAccountRepository users,
            VerifiedPhoneTickets tickets,
            MinimumAnswerTime minimumAnswerTime,
            PasswordPolicy policy,
            PasswordHasher hasher,
            PasswordStore store,
            SecurityAlerts alerts,
            OtpProperties otp,
            AccountProperties properties) {
        this.rateLimiter = rateLimiter;
        this.otpService = otpService;
        this.users = users;
        this.tickets = tickets;
        this.minimumAnswerTime = minimumAnswerTime;
        this.policy = policy;
        this.hasher = hasher;
        this.store = store;
        this.alerts = alerts;
        this.otp = otp;
        this.properties = properties;
    }

    CodeRequested request(String text, InetAddress ip) {
        return minimumAnswerTime.atLeast(
                properties.minimumAnswerTime(), () -> requestCode(text, ip));
    }

    private CodeRequested requestCode(String text, InetAddress ip) {
        Identifier identifier = Identifier.parse(text);
        String subject = identifier.rateLimitSubject();
        limit(
                List.of(
                        new RateLimit(
                                "forgot-ip-hour",
                                ClientIp.rateLimitSubject(ip),
                                otp.perIpPerHour(),
                                HOUR),
                        new RateLimit("forgot-id-cooldown", subject, 1, otp.resendCooldown()),
                        new RateLimit("forgot-id-hour", subject, otp.perPhonePerHour(), HOUR),
                        new RateLimit("forgot-id-day", subject, otp.perPhonePerDay(), DAY)));

        Optional<UserAccount> account = activeAccount(identifier);
        if (account.isPresent()) {
            send(PhoneNumber.parse(account.get().getPhone()), ip, account.get());
        } else {
            countWithoutSending(identifier, ip);
        }
        return new CodeRequested(
                identifier.isPhone() ? identifier.phone().masked() : null,
                otp.resendCooldown().toSeconds(),
                otp.validFor().toSeconds());
    }

    CodeVerified verify(String text, String code, InetAddress ip) {
        return minimumAnswerTime.atLeast(
                properties.minimumAnswerTime(), () -> verifyCode(text, code, ip));
    }

    private CodeVerified verifyCode(String text, String code, InetAddress ip) {
        Identifier identifier = Identifier.parse(text);
        limit(
                List.of(
                        new RateLimit(
                                "forgot-verify-ip-hour",
                                ClientIp.rateLimitSubject(ip),
                                properties.verifyPerIpPerHour(),
                                HOUR),
                        new RateLimit(
                                "forgot-verify-id-hour",
                                identifier.rateLimitSubject(),
                                properties.verifyPerIdentifierPerHour(),
                                HOUR)));

        Optional<PhoneNumber> phone =
                identifier.isPhone()
                        ? Optional.of(identifier.phone())
                        : activeAccount(identifier)
                                .map(account -> PhoneNumber.parse(account.getPhone()));
        if (phone.isEmpty()) {
            // An email address with an account is checked with the OTP service, which counts the
            // check per client address; so is one without, or the next check would tell them apart.
            otpService.verifyWithoutPhone(PURPOSE, ip);
            throw AccountException.codeRejected();
        }
        OtpVerifyResult result = otpService.verify(phone.get(), PURPOSE, code, ip);
        switch (result.status()) {
            case VERIFIED -> {
                if (users.findByPhone(phone.get().e164())
                        .filter(ForgotPasswordService::isActive)
                        .isEmpty()) {
                    throw AccountException.codeRejected();
                }
                VerifiedPhoneTickets.Ticket ticket =
                        tickets.issue(phone.get(), PURPOSE, properties.ticketValidFor());
                return new CodeVerified(ticket.value(), ticket.validFor().toSeconds());
            }
            case LIMITED -> {
                // A number is checked whether or not it has an account, so both get this.
                // Behind an email address only a known account reaches the OTP service.
                if (identifier.isPhone()) {
                    throw AccountException.tooManyAttempts(result.retryAfter());
                }
                throw AccountException.codeRejected();
            }
            default -> throw AccountException.codeRejected();
        }
    }

    void reset(String ticket, String newPassword, InetAddress ip, String userAgent) {
        limit(
                List.of(
                        new RateLimit(
                                "forgot-reset-ip-hour",
                                ClientIp.rateLimitSubject(ip),
                                properties.resetPerIpPerHour(),
                                HOUR)));
        PhoneNumber phone =
                tickets.peekPhone(ticket, PURPOSE).orElseThrow(AccountException::ticketRejected);
        Optional<UserAccount> found =
                users.findByPhone(phone.e164()).filter(ForgotPasswordService::isActive);
        if (found.isEmpty()) {
            tickets.consumePhone(ticket, PURPOSE);
            throw AccountException.ticketRejected();
        }
        UserAccount user = found.get();
        Set<PasswordPolicy.Problem> problems =
                policy.checkChange(newPassword, phone.e164(), user.getPasswordHash());
        if (!problems.isEmpty()) {
            throw AccountException.passwordRejected(problems);
        }
        String newHash = hasher.hash(newPassword);
        if (!tickets.consumePhone(ticket, PURPOSE).map(phone::equals).orElse(false)) {
            // Another request used the ticket in the meantime.
            throw AccountException.ticketRejected();
        }
        int ended = store.reset(user.getId(), newHash, ip, userAgent);
        log.info("Password reset. user={} sessionsEnded={}", user.getId(), ended);
        try {
            alerts.passwordChanged(user.getId(), SecurityAlerts.PasswordChange.RESET);
        } catch (RuntimeException failed) {
            log.error(
                    "Security alert failed: {}. user={}",
                    failed.getClass().getName(),
                    user.getId());
        }
    }

    private void send(PhoneNumber phone, InetAddress ip, UserAccount account) {
        try {
            OtpRequestResult result = otpService.request(phone, PURPOSE, ip);
            if (!result.sent()) {
                log.info("Reset code not sent: {}. user={}", result.status(), account.getId());
            }
        } catch (OtpDeliveryException failed) {
            log.warn("Reset code could not be delivered. user={}", account.getId());
        }
    }

    /**
     * For a number or email address without an active account: the limits of the OTP service count
     * exactly as {@link #send} counts them for an account, without a code. Those limits are shared
     * with login and sign-up, so a request that counted only for accounts would show in the next
     * login or sign-up from the same address or for the same number.
     */
    private void countWithoutSending(Identifier identifier, InetAddress ip) {
        if (!identifier.isPhone()) {
            otpService.countRequestWithoutPhone(ip);
            return;
        }
        try {
            otpService.requestWithoutSending(identifier.phone(), PURPOSE, ip);
        } catch (OtpDeliveryException noSender) {
            // No SMS provider is set up: the same as for an account, which is logged in send().
            log.debug("No OTP sender for a reset request without an account");
        }
    }

    private Optional<UserAccount> activeAccount(Identifier identifier) {
        Optional<UserAccount> account =
                identifier.isPhone()
                        ? users.findByPhone(identifier.phone().e164())
                        : users.findByEmail(identifier.email());
        return account.filter(ForgotPasswordService::isActive);
    }

    private static boolean isActive(UserAccount account) {
        return account.getStatus() == UserStatus.ACTIVE;
    }

    private void limit(List<RateLimit> limits) {
        RateLimitDecision decision = rateLimiter.check(limits);
        if (!decision.allowed()) {
            throw AccountException.tooManyAttempts(decision.retryAfter());
        }
    }
}
