package com.elitecloakroom.api.login;

import com.elitecloakroom.api.auth.AuthController.AccessTokenResponse;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.otp.OtpRequestResult;
import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.user.InvalidPhoneNumberException;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.web.ClientIp;
import com.elitecloakroom.api.web.ProblemWriter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Login with a password or a code, and "log out on all devices". Every address is under {@code
 * /api/v1/auth}, so the refresh cookie reaches it and {@code OriginCheckFilter} lets only the
 * website call it (CSRF, see docs/security.md). A login answers like a refresh: the refresh token
 * in the cookie, the access token in the body. There is no address to go to afterwards: the website
 * keeps its own return path ("continue booking"), so the API has no redirect that could be misused.
 */
@RestController
@Tag(name = "Login")
public class LoginController {

    public static final String PASSWORD = RefreshCookie.PATH + "/login/password";
    public static final String OTP_REQUEST = RefreshCookie.PATH + "/login/otp/request";
    public static final String OTP_VERIFY = RefreshCookie.PATH + "/login/otp/verify";
    public static final String LOGOUT_ALL = RefreshCookie.PATH + "/logout-all";

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);

    private final PasswordLoginService passwordLogin;
    private final OtpLoginService otpLogin;
    private final SessionService sessions;
    private final ProblemWriter problemWriter;
    private final Clock clock;

    LoginController(
            PasswordLoginService passwordLogin,
            OtpLoginService otpLogin,
            SessionService sessions,
            ProblemWriter problemWriter,
            Clock clock) {
        this.passwordLogin = passwordLogin;
        this.otpLogin = otpLogin;
        this.sessions = sessions;
        this.problemWriter = problemWriter;
        this.clock = clock;
    }

    /**
     * @param identifier a mobile number or an email address
     * @param password at most 1024 characters; a longer one can never be right
     */
    public record PasswordLoginRequest(
            @NotBlank @Size(max = 254) String identifier,
            @NotEmpty @Size(max = 1024) String password) {

        /** Without the password and the identifier. */
        @Override
        public String toString() {
            return "PasswordLoginRequest[hidden]";
        }
    }

    /**
     * @param phone a mobile number as typed
     */
    public record OtpRequest(@NotBlank @Size(max = 32) String phone) {

        @Override
        public String toString() {
            return "OtpRequest[hidden]";
        }
    }

    /**
     * @param phone the same number as for the request
     * @param code the 6 digits from the SMS
     */
    public record OtpVerifyRequest(
            @NotBlank @Size(max = 32) String phone, @NotBlank @Size(max = 16) String code) {

        @Override
        public String toString() {
            return "OtpVerifyRequest[hidden]";
        }
    }

    /**
     * The same answer whether or not a code was sent.
     *
     * @param codeSentTo the number, with all but the last two digits hidden
     * @param resendAfter seconds until a new code may be requested
     * @param validFor seconds that a code can be used
     */
    public record OtpSentResponse(String codeSentTo, long resendAfter, long validFor) {}

    @Operation(
            summary = "Log in with a password",
            description =
                    "Phone number or email, and password. Sets the refresh cookie and answers an"
                            + " access token. Every failure answers 401 with the same body. After 5"
                            + " wrong passwords, password login answers 429 with Retry-After for 15"
                            + " minutes; OTP login still works. Needs the Origin header of the"
                            + " website.")
    @PostMapping(
            path = PASSWORD,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AccessTokenResponse loginWithPassword(
            @Valid @RequestBody PasswordLoginRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        IssuedTokens tokens =
                passwordLogin.login(
                        body.identifier(),
                        body.password(),
                        request.getHeader(HttpHeaders.USER_AGENT),
                        ClientIp.of(request));
        return started(tokens, response);
    }

    @Operation(
            summary = "Send a login code",
            description =
                    "Sends a 6-digit code by SMS if the number has an account. Answers 202 with the"
                            + " same body either way. 429 with Retry-After while a code was just sent"
                            + " or a limit is reached. Needs the Origin header of the website.")
    @PostMapping(
            path = OTP_REQUEST,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OtpSentResponse> requestCode(
            @Valid @RequestBody OtpRequest body, HttpServletRequest request) {
        PhoneNumber phone = PhoneNumber.parse(body.phone());
        OtpRequestResult result = otpLogin.request(phone, ClientIp.of(request));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(
                        new OtpSentResponse(
                                phone.masked(),
                                result.retryAfter().toSeconds(),
                                result.validFor().toSeconds()));
    }

    @Operation(
            summary = "Log in with a code",
            description =
                    "Checks the code from the SMS. Sets the refresh cookie and answers an access"
                            + " token. A wrong or expired code answers 401 with the same body"
                            + " every time. Works while password login is paused. Needs the"
                            + " Origin header of the website.")
    @PostMapping(
            path = OTP_VERIFY,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AccessTokenResponse loginWithCode(
            @Valid @RequestBody OtpVerifyRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        IssuedTokens tokens =
                otpLogin.verify(
                        PhoneNumber.parse(body.phone()),
                        body.code(),
                        request.getHeader(HttpHeaders.USER_AGENT),
                        ClientIp.of(request));
        return started(tokens, response);
    }

    @Operation(
            summary = "Log out on all devices",
            description =
                    "Ends every session of the user and deletes the cookie. Needs an access token"
                            + " and the Origin header of the website. Access tokens that were already"
                            + " issued work until they run out, at most 15 minutes.")
    @PostMapping(LOGOUT_ALL)
    public ResponseEntity<Void> logoutAll(
            @AuthenticationPrincipal AuthenticatedUser user, HttpServletResponse response) {
        sessions.revokeAllForUser(user.id(), RevokeReason.LOGOUT);
        RefreshCookie.clear(response);
        return ResponseEntity.noContent().build();
    }

    private AccessTokenResponse started(IssuedTokens tokens, HttpServletResponse response) {
        RefreshCookie.set(
                response,
                tokens.refreshToken(),
                Duration.between(clock.instant(), tokens.refreshExpiresAt()));
        return new AccessTokenResponse(
                tokens.accessToken().value(), tokens.accessToken().lifetime().toSeconds());
    }

    /** The text and the code of the kind, never the reason behind it. */
    @ExceptionHandler
    void refused(
            LoginRefusedException exception,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("code", exception.getKind().name());
        Duration retryAfter = exception.getRetryAfter();
        if (!retryAfter.isZero()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter.toSeconds()));
            properties.put("retryAfter", retryAfter.toSeconds());
        }
        problemWriter.write(
                request,
                response,
                exception.getKind().status(),
                exception.getKind().detail(),
                properties);
    }

    /** The message never repeats the number. */
    @ExceptionHandler
    void notAPhoneNumber(
            InvalidPhoneNumberException exception,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        log.info("Login refused: not a mobile number");
        problemWriter.write(
                request,
                response,
                HttpStatus.BAD_REQUEST,
                "Enter a valid 10-digit mobile number.",
                Map.of("code", "INVALID_PHONE"));
    }
}
