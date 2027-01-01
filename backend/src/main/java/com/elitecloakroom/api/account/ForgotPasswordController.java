package com.elitecloakroom.api.account;

import com.elitecloakroom.api.web.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Forgot password" (B4), without a login. Open to everyone, but only from the website: {@code
 * OriginCheckFilter} refuses another {@code Origin} (CSRF, see docs/security.md). The answers do
 * not reveal whether an account exists: see {@link ForgotPasswordService}.
 */
@RestController
@Tag(name = "Login")
public class ForgotPasswordController {

    public static final String BASE = "/api/v1/auth/password/forgot";
    public static final String REQUEST = BASE + "/request";
    public static final String VERIFY = BASE + "/verify";
    public static final String RESET = BASE + "/reset";

    private final ForgotPasswordService forgotPassword;
    private final AccountErrors errors;

    ForgotPasswordController(ForgotPasswordService forgotPassword, AccountErrors errors) {
        this.forgotPassword = forgotPassword;
        this.errors = errors;
    }

    /**
     * @param identifier a mobile number or the email address of the account
     */
    public record CodeRequest(@NotNull @Size(max = 254) String identifier) {

        @Override
        public String toString() {
            return "CodeRequest[hidden]";
        }
    }

    /**
     * @param identifier what was sent to {@code request}
     * @param code the 6 digits of the SMS
     */
    public record VerifyRequest(
            @NotNull @Size(max = 254) String identifier, @NotNull @Size(max = 16) String code) {

        @Override
        public String toString() {
            return "VerifyRequest[hidden]";
        }
    }

    /**
     * @param ticket from {@code verify}
     */
    public record ResetRequest(
            @NotNull @Size(max = 64) String ticket, @NotNull String newPassword) {

        @Override
        public String toString() {
            return "ResetRequest[hidden]";
        }
    }

    /**
     * The answer to asking for a code, the same whether or not a code was sent.
     *
     * @param codeSentTo the number typed, masked ({@code +91********10}), or {@code null} when an
     *     email address was typed: the number of its account is not shown
     * @param resendAfter seconds until another code may be asked for
     * @param validFor seconds that a code can be used
     */
    public record CodeRequested(String codeSentTo, long resendAfter, long validFor) {}

    /**
     * @param ticket single-use, for {@code reset}
     * @param validFor seconds that the ticket can be used
     */
    public record CodeVerified(String ticket, long validFor) {

        /** Without the ticket. */
        @Override
        public String toString() {
            return "CodeVerified[validFor=" + validFor + "]";
        }
    }

    @Operation(
            summary = "Ask for a reset code (B4 step 1)",
            description =
                    "Sends a 6-digit code by SMS to the phone of an active account with this mobile"
                            + " number or email address. The answer is the same 202 when there is no"
                            + " such account. codeSentTo is the masked number typed, or null for an"
                            + " email address. 429 with Retry-After: one request per 30 seconds, 5 per"
                            + " hour and 10 per day per number or address, 20 per hour per client.")
    @PostMapping(
            path = REQUEST,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CodeRequested> request(
            @Valid @RequestBody CodeRequest body, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(forgotPassword.request(body.identifier(), ClientIp.of(request)));
    }

    @Operation(
            summary = "Check the reset code (B4 step 2)",
            description =
                    "A right code gives a single-use ticket for the new password, valid for 10"
                            + " minutes. A wrong or expired code, or no account, gets 400"
                            + " CODE_INVALID. 429 with Retry-After after too many checks.")
    @PostMapping(
            path = VERIFY,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public CodeVerified verify(@Valid @RequestBody VerifyRequest body, HttpServletRequest request) {
        return forgotPassword.verify(body.identifier(), body.code(), ClientIp.of(request));
    }

    @Operation(
            summary = "Set the new password (B4 step 3)",
            description =
                    "Uses up the ticket, stores the new password, ends every login and ends a"
                            + " cool-down after wrong passwords. Does not log in: 204, then the user"
                            + " logs in. 400 TICKET_INVALID, 422 PASSWORD_RULES (the ticket still"
                            + " works), 429 with Retry-After.")
    @PostMapping(path = RESET, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> reset(
            @Valid @RequestBody ResetRequest body, HttpServletRequest request) {
        forgotPassword.reset(
                body.ticket(),
                body.newPassword(),
                ClientIp.of(request),
                request.getHeader(HttpHeaders.USER_AGENT));
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler
    void refused(AccountException refused, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        errors.write(refused, request, response);
    }
}
