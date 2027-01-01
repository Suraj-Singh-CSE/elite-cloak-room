package com.elitecloakroom.api.user;

import com.elitecloakroom.api.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** "Who am I": the account of the access token, for the navbar and the dashboard. */
@RestController
@Tag(name = "Account")
public class MeController {

    public static final String PATH = "/api/v1/me";

    private final UserAccountRepository users;

    MeController(UserAccountRepository users) {
        this.users = users;
    }

    /**
     * What the website may show. Never a hash, a counter or the whole phone number.
     *
     * @param phoneMasked the phone number with all but the last two digits hidden
     * @param email the email address, or {@code null}
     * @param hasPassword whether the account can log in with a password
     */
    public record MeResponse(
            UUID id,
            String fullName,
            String phoneMasked,
            String email,
            UserRole role,
            boolean hasPassword,
            Instant createdAt) {}

    @Operation(
            summary = "Who am I",
            description =
                    "The account of the access token. 401 if the account is gone, locked or"
                            + " disabled.")
    @GetMapping(path = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public MeResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        UserAccount account =
                users.findById(user.id())
                        .filter(found -> found.getStatus() == UserStatus.ACTIVE)
                        .orElseThrow(
                                () ->
                                        new InsufficientAuthenticationException(
                                                "The account cannot log in"));
        return new MeResponse(
                account.getId(),
                account.getFullName(),
                masked(account.getPhone()),
                account.getEmail(),
                account.getRole(),
                account.hasPassword(),
                account.getCreatedAt());
    }

    /**
     * {@code +91********10}: the country code and the last two digits, like {@link
     * PhoneNumber#masked()}, also for a number that is not Indian.
     */
    static String masked(String e164) {
        return e164.substring(0, 3)
                + "*".repeat(e164.length() - 5)
                + e164.substring(e164.length() - 2);
    }
}
