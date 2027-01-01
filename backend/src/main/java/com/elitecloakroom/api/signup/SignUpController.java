package com.elitecloakroom.api.signup;

import com.elitecloakroom.api.auth.AuthController.AccessTokenResponse;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.otp.OtpRequestResult;
import com.elitecloakroom.api.otp.VerifiedPhoneTickets;
import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.signup.SignUpException.FieldProblem;
import com.elitecloakroom.api.signup.SignUpService.NewAccount;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.web.ClientIp;
import com.elitecloakroom.api.web.MinimumAnswerTime;
import com.elitecloakroom.api.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The sign-up addresses of the website (design D-B1, steps 1 to 3). They need no access token.
 * {@code OriginCheckFilter} lets only the website call them, like refresh and logout, because the
 * last step sets the refresh cookie. See {@link SignUpService} and docs/security.md.
 */
@RestController
@Tag(name = "Sign-up")
public class SignUpController {

    public static final String BASE = RefreshCookie.PATH + "/sign-up";
    public static final String START = BASE + "/start";
    public static final String RESEND = BASE + "/resend";
    public static final String VERIFY = BASE + "/verify";
    public static final String COMPLETE = BASE + "/complete";

    /** Every sign-up address, for the security rules. */
    public static final String ALL = BASE + "/*";

    private static final Logger log = LoggerFactory.getLogger(SignUpController.class);

    private final SignUpService signUp;
    private final PasswordPolicy passwordPolicy;
    private final MinimumAnswerTime minimumAnswerTime;
    private final SignUpProperties properties;
    private final Clock clock;

    SignUpController(
            SignUpService signUp,
            PasswordPolicy passwordPolicy,
            MinimumAnswerTime minimumAnswerTime,
            SignUpProperties properties,
            Clock clock) {
        this.signUp = signUp;
        this.passwordPolicy = passwordPolicy;
        this.minimumAnswerTime = minimumAnswerTime;
        this.properties = properties;
        this.clock = clock;
    }

    /** Step 1. The details are only checked here; they come again with step 3. */
    public record StartRequest(String fullName, String phone, String email) {

        /** Without personal data. */
        @Override
        public String toString() {
            return "StartRequest[]";
        }
    }

    /** "Resend" on step 2. */
    public record ResendRequest(String phone) {

        @Override
        public String toString() {
            return "ResendRequest[]";
        }
    }

    /** Step 2. */
    public record VerifyRequest(String phone, String code) {

        /** Without the code. */
        @Override
        public String toString() {
            return "VerifyRequest[]";
        }
    }

    /** Step 3, with the details of step 1 and the ticket of step 2. */
    public record CompleteRequest(
            String ticket,
            String phone,
            String fullName,
            String email,
            String password,
            Boolean acceptedTerms,
            Boolean whatsappUpdates) {

        /** Without the ticket, the password and personal data. */
        @Override
        public String toString() {
            return "CompleteRequest[]";
        }
    }

    /**
     * The same for a number with and without an account.
     *
     * @param codeSentTo the number, hidden but for the last two digits
     * @param resendAfter seconds until "Resend" may be used
     * @param validFor seconds that the code can be used
     */
    public record CodeSentResponse(String codeSentTo, long resendAfter, long validFor) {}

    /**
     * @param ticket for step 3; used once
     * @param validFor seconds that the ticket can be used
     */
    public record VerifiedResponse(String ticket, long validFor) {

        /** Without the ticket. */
        @Override
        public String toString() {
            return "VerifiedResponse[validFor=" + validFor + "]";
        }
    }

    @Operation(
            summary = "Sign-up step 1: send a code",
            description =
                    "Checks the details and sends a 6-digit code to the phone. Answers 202 with the"
                            + " same body whether or not the number already has an account; a"
                            + " number with an account gets no code. 429 with Retry-After when"
                            + " a limit or the resend cooldown refuses it. Every answer takes at"
                            + " least app.sign-up.minimum-answer-time (400 ms).")
    @PostMapping(
            path = START,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CodeSentResponse start(@RequestBody StartRequest body, HttpServletRequest request) {
        return minimumAnswerTime.atLeast(
                properties.minimumAnswerTime(),
                () -> {
                    List<FieldProblem> problems = new ArrayList<>();
                    SignUpInput.fullName(body.fullName(), problems);
                    PhoneNumber phone = SignUpInput.phone(body.phone(), problems);
                    SignUpInput.email(body.email(), problems);
                    throwIfAny(problems);
                    return codeSent(phone, signUp.requestCode(phone, ClientIp.of(request)));
                });
    }

    @Operation(
            summary = "Sign-up step 2: send a new code",
            description = "The same as step 1 with the number only, for \"Resend\".")
    @PostMapping(
            path = RESEND,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CodeSentResponse resend(@RequestBody ResendRequest body, HttpServletRequest request) {
        return minimumAnswerTime.atLeast(
                properties.minimumAnswerTime(),
                () -> {
                    List<FieldProblem> problems = new ArrayList<>();
                    PhoneNumber phone = SignUpInput.phone(body.phone(), problems);
                    throwIfAny(problems);
                    return codeSent(phone, signUp.requestCode(phone, ClientIp.of(request)));
                });
    }

    @Operation(
            summary = "Sign-up step 2: check the code",
            description =
                    "Answers a single-use ticket for step 3, valid for 15 minutes. A wrong code and"
                            + " no code at all get the same 400 (code-not-accepted).")
    @PostMapping(
            path = VERIFY,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public VerifiedResponse verify(@RequestBody VerifyRequest body, HttpServletRequest request) {
        List<FieldProblem> problems = new ArrayList<>();
        PhoneNumber phone = SignUpInput.phone(body.phone(), problems);
        throwIfAny(problems);
        VerifiedPhoneTickets.Ticket ticket =
                signUp.verify(phone, body.code(), ClientIp.of(request));
        return new VerifiedResponse(ticket.value(), ticket.validFor().toSeconds());
    }

    @Operation(
            summary = "Sign-up step 3: make the account",
            description =
                    "Makes the account with the ticket of step 2 and logs it in: the refresh token"
                            + " goes into the cookie, the access token into the body. 409 when the"
                            + " number or the email address cannot be used.")
    @PostMapping(
            path = COMPLETE,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccessTokenResponse complete(
            @RequestBody CompleteRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        List<FieldProblem> problems = new ArrayList<>();
        PhoneNumber phone = SignUpInput.phone(body.phone(), problems);
        String fullName = SignUpInput.fullName(body.fullName(), problems);
        String email = SignUpInput.email(body.email(), problems);
        SignUpInput.password(body.password(), phone, passwordPolicy, problems);
        SignUpInput.acceptedTerms(body.acceptedTerms(), problems);
        throwIfAny(problems);

        IssuedTokens tokens =
                signUp.complete(
                        new NewAccount(
                                body.ticket(),
                                phone,
                                fullName,
                                email,
                                body.password(),
                                Boolean.TRUE.equals(body.whatsappUpdates())),
                        request.getHeader(HttpHeaders.USER_AGENT),
                        ClientIp.of(request));
        RefreshCookie.set(
                response,
                tokens.refreshToken(),
                Duration.between(clock.instant(), tokens.refreshExpiresAt()));
        return new AccessTokenResponse(
                tokens.accessToken().value(), tokens.accessToken().lifetime().toSeconds());
    }

    /**
     * RFC 9457 with a fixed text per reason, a {@code reason} key for the screens, the fields that
     * are not valid and, for 429, the seconds to wait in {@code Retry-After} and in the body.
     */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> refused(SignUpException refused, HttpServletRequest request) {
        SignUpException.Reason reason = refused.reason();
        log.info("Sign-up refused: {}", reason);
        ProblemDetail problem = Problems.create(reason.status, request);
        problem.setDetail(reason.detail);
        problem.setProperty("reason", reason.key);
        if (!refused.fieldProblems().isEmpty()) {
            problem.setProperty("errors", refused.fieldProblems());
        }
        ResponseEntity.BodyBuilder answer =
                ResponseEntity.status(reason.status)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (refused.retryAfter() != null) {
            long seconds = Math.max(1, refused.retryAfter().toSeconds());
            problem.setProperty("retryAfter", seconds);
            answer.header(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
        }
        return answer.body(problem);
    }

    private static void throwIfAny(List<FieldProblem> problems) {
        if (!problems.isEmpty()) {
            throw SignUpException.invalid(problems);
        }
    }

    private static CodeSentResponse codeSent(PhoneNumber phone, OtpRequestResult result) {
        return new CodeSentResponse(
                phone.masked(), result.retryAfter().toSeconds(), result.validFor().toSeconds());
    }
}
