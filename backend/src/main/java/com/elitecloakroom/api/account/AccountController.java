package com.elitecloakroom.api.account;

import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.web.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The account of the logged-in user. Needs an access token in {@code Authorization: Bearer}. */
@RestController
@Tag(name = "Account")
public class AccountController {

    public static final String PASSWORD = "/api/v1/account/password";

    private final ChangePasswordService changePassword;
    private final AccountErrors errors;

    AccountController(ChangePasswordService changePassword, AccountErrors errors) {
        this.changePassword = changePassword;
        this.errors = errors;
    }

    /** The body of a password change. Prints without the passwords. */
    public record ChangePasswordRequest(
            @NotNull String currentPassword, @NotNull String newPassword) {

        @Override
        public String toString() {
            return "ChangePasswordRequest[hidden]";
        }
    }

    @Operation(
            summary = "Change the password (D17)",
            description =
                    "Checks the current password and the rules, stores the new password and ends"
                            + " every other login; this one stays. 400 CURRENT_PASSWORD_WRONG, 409"
                            + " NO_PASSWORD (an account that logs in with OTP only: use Forgot"
                            + " password), 422 PASSWORD_RULES with the broken rules, 429 with"
                            + " Retry-After after 5 attempts in 15 minutes.")
    @PostMapping(path = PASSWORD, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> changePassword(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody ChangePasswordRequest body,
            HttpServletRequest request) {
        changePassword.change(
                user,
                body.currentPassword(),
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
