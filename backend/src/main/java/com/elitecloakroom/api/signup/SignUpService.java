package com.elitecloakroom.api.signup;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpRequestResult;
import com.elitecloakroom.api.otp.OtpService;
import com.elitecloakroom.api.otp.OtpVerifyResult;
import com.elitecloakroom.api.otp.VerifiedPhoneTickets;
import com.elitecloakroom.api.ratelimit.RateLimit;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.signup.SignUpException.Reason;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.web.ClientIp;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign-up in three steps (design D-B1): details and a code to the phone, the code, then the
 * password. See docs/security.md, "Sign-up today".
 *
 * <ul>
 *   <li><b>No account is revealed.</b> Asking for a code answers the same for a number that has an
 *       account: no code is made or sent ({@link OtpService#requestWithoutSending}), but the limits
 *       and the cooldown run exactly as for a new number. Checking a code gives one answer for a
 *       wrong code and for no code at all.
 *   <li><b>Nothing is stored before the phone is verified.</b> The details of step 1 and the
 *       password of step 3 come with the last request, together with the ticket of step 2. Someone
 *       who starts a sign-up for another person's number therefore cannot put their own password or
 *       address into that person's sign-up.
 *   <li><b>The ticket</b> proves that the phone was verified ({@link VerifiedPhoneTickets}). It is
 *       used up right before the account is made; everything that can be checked before is checked
 *       before, so a typing mistake does not cost a new code.
 *   <li><b>A race</b> for the same number (two sign-ups at once) ends in the unique constraint of
 *       {@code users.phone}: one account, and 409 for the other request.
 * </ul>
 */
@Service
class SignUpService {

    private static final Logger log = LoggerFactory.getLogger(SignUpService.class);
    private static final Duration HOUR = Duration.ofHours(1);

    /** The unique constraints of {@code users} that a sign-up can hit. */
    private static final String PHONE_KEY = "users_phone_key";

    private static final String EMAIL_KEY = "users_email_lower_key";

    private final OtpService otpService;
    private final VerifiedPhoneTickets tickets;
    private final RateLimiter rateLimiter;
    private final UserAccountRepository users;
    private final PasswordHasher passwordHasher;
    private final SessionService sessions;
    private final AuditLog auditLog;
    private final SignUpProperties properties;
    private final TransactionTemplate transactions;
    private final Clock clock;

    SignUpService(
            OtpService otpService,
            VerifiedPhoneTickets tickets,
            RateLimiter rateLimiter,
            UserAccountRepository users,
            PasswordHasher passwordHasher,
            SessionService sessions,
            AuditLog auditLog,
            SignUpProperties properties,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.otpService = otpService;
        this.tickets = tickets;
        this.rateLimiter = rateLimiter;
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.sessions = sessions;
        this.auditLog = auditLog;
        this.properties = properties;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Steps 1 and 2 (start, resend): a code to the phone, unless it has an account. The answer is
     * the same either way.
     *
     * @return the result, always {@code SENT}
     * @throws SignUpException {@code TOO_MANY} with the time to wait
     */
    OtpRequestResult requestCode(PhoneNumber phone, InetAddress ip) {
        RateLimitDecision limit =
                rateLimiter.check(
                        List.of(
                                new RateLimit(
                                        "sign-up-code-ip-hour",
                                        ClientIp.rateLimitSubject(ip),
                                        properties.codePerIpPerHour(),
                                        HOUR),
                                new RateLimit(
                                        "sign-up-code-phone-hour",
                                        "phone:" + phone.e164(),
                                        properties.codePerPhonePerHour(),
                                        HOUR)));
        if (!limit.allowed()) {
            throw SignUpException.tooMany(limit.retryAfter());
        }
        // Both branches use the same limits and cooldown of the OTP service, so a second request
        // within the cooldown is refused in both cases alike.
        OtpRequestResult result =
                users.existsByPhone(phone.e164())
                        ? otpService.requestWithoutSending(phone, OtpPurpose.SIGN_UP, ip)
                        : otpService.request(phone, OtpPurpose.SIGN_UP, ip);
        if (!result.sent()) {
            throw SignUpException.tooMany(result.retryAfter());
        }
        return result;
    }

    /**
     * Step 2: checks the code and, if it is right, issues a ticket for step 3.
     *
     * @throws SignUpException {@code CODE_NOT_ACCEPTED} for a wrong code and for no code alike;
     *     {@code TOO_MANY} when the address checked too many codes
     */
    VerifiedPhoneTickets.Ticket verify(PhoneNumber phone, String code, InetAddress ip) {
        OtpVerifyResult result = otpService.verify(phone, OtpPurpose.SIGN_UP, code, ip);
        return switch (result.status()) {
            case VERIFIED -> tickets.issue(phone, OtpPurpose.SIGN_UP);
            case LIMITED -> throw SignUpException.tooMany(result.retryAfter());
            case WRONG_CODE, NEW_CODE_NEEDED -> throw SignUpException.of(Reason.CODE_NOT_ACCEPTED);
        };
    }

    /** The checked values of step 3, with the details of step 1. */
    record NewAccount(
            String ticket,
            PhoneNumber phone,
            String fullName,
            String email,
            String password,
            boolean whatsappUpdates) {

        /** Without the ticket and the password, and without personal data. */
        @Override
        public String toString() {
            return "NewAccount[phone=" + phone + "]";
        }
    }

    /**
     * Step 3: makes the account and logs it in. Writes {@code SIGN_UP}, {@code PHONE_VERIFIED} and
     * {@code LOGIN_SUCCEEDED}.
     *
     * @throws SignUpException {@code TOO_MANY}, {@code TICKET_NOT_VALID}, {@code PHONE_TAKEN} or
     *     {@code EMAIL_TAKEN}
     */
    IssuedTokens complete(NewAccount account, String userAgent, InetAddress ip) {
        RateLimitDecision limit =
                rateLimiter.check(
                        "sign-up-complete-ip-hour",
                        ClientIp.rateLimitSubject(ip),
                        properties.completePerIpPerHour(),
                        HOUR);
        if (!limit.allowed()) {
            throw SignUpException.tooMany(limit.retryAfter());
        }
        // Checked without using the ticket up: until it is used, a mistake can still be fixed.
        if (!tickets.isValid(account.ticket(), account.phone(), OtpPurpose.SIGN_UP)) {
            throw SignUpException.of(Reason.TICKET_NOT_VALID);
        }
        // Only someone who has just verified a phone gets this far, at most 20 times an hour.
        if (account.email() != null && users.existsByEmail(account.email())) {
            throw SignUpException.of(Reason.EMAIL_TAKEN);
        }
        String passwordHash = passwordHasher.hash(account.password());
        if (!tickets.consume(account.ticket(), account.phone(), OtpPurpose.SIGN_UP)) {
            // Another request used it in the meantime, or it has just expired.
            throw SignUpException.of(Reason.TICKET_NOT_VALID);
        }
        try {
            IssuedTokens tokens =
                    transactions.execute(
                            status ->
                                    create(account, passwordHash, userAgent, ip, clock.instant()));
            log.info("Signed up: session={}", tokens.sessionId());
            return tokens;
        } catch (DataIntegrityViolationException conflict) {
            String constraint = constraintName(conflict);
            if (constraint != null && constraint.endsWith(EMAIL_KEY)) {
                throw SignUpException.of(Reason.EMAIL_TAKEN);
            }
            if (constraint != null && constraint.endsWith(PHONE_KEY)) {
                log.info("Sign-up refused: the phone has an account");
                throw SignUpException.of(Reason.PHONE_TAKEN);
            }
            throw conflict;
        }
    }

    private IssuedTokens create(
            NewAccount account,
            String passwordHash,
            String userAgent,
            InetAddress ip,
            Instant now) {
        UserAccount user = new UserAccount(account.fullName(), account.phone().e164(), now);
        user.markPhoneVerified(now);
        user.changeEmail(account.email(), now);
        user.changePasswordHash(passwordHash, now);
        user.acceptTerms(now);
        user.changeWhatsappUpdates(account.whatsappUpdates(), now);
        // Flushed here, so a taken phone or email fails inside this method, not at the commit.
        users.saveAndFlush(user);
        auditLog.record(
                AuditEventType.SIGN_UP,
                user.getId(),
                ip,
                userAgent,
                Map.of(
                        "withEmail",
                        account.email() != null,
                        "whatsappUpdates",
                        account.whatsappUpdates()));
        auditLog.record(
                AuditEventType.PHONE_VERIFIED,
                user.getId(),
                ip,
                userAgent,
                Map.of("purpose", OtpPurpose.SIGN_UP));
        return sessions.create(user, userAgent, ip);
    }

    /**
     * The name of the constraint that refused the row, in lower case, or {@code null}. Hibernate
     * reads it from the error of PostgreSQL, which keeps the name even though the driver leaves out
     * the values ({@code logServerErrorDetail=false}).
     */
    private static String constraintName(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && violation.getConstraintName() != null) {
                return normalize(violation.getConstraintName());
            }
        }
        return null;
    }

    private static String normalize(String name) {
        return name.replace("\"", "").toLowerCase(Locale.ROOT);
    }
}
