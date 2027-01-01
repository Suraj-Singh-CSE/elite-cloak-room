package com.elitecloakroom.api.address;

import com.elitecloakroom.api.address.AddressService.AddressRequest;
import com.elitecloakroom.api.address.AddressService.AddressView;
import com.elitecloakroom.api.booking.StudentRateLimits;
import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.web.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saved addresses (D15). Every address needs an access token and works only on the caller's own
 * addresses: another student's address answers 404 like a missing one. The limits are those of the
 * booking addresses ({@link StudentRateLimits}), counted together.
 */
@RestController
@Tag(name = "Addresses")
public class AddressController {

    public static final String ADDRESSES = "/api/v1/addresses";
    public static final String ADDRESS = "/api/v1/addresses/{addressId}";

    /** The list, as an object so that fields can be added later. */
    public record AddressList(List<AddressView> addresses) {}

    private final AddressService service;
    private final StudentRateLimits limits;

    AddressController(AddressService service, StudentRateLimits limits) {
        this.service = service;
        this.limits = limits;
    }

    @Operation(summary = "My saved addresses", description = "Not archived, the oldest first.")
    @GetMapping(path = ADDRESSES)
    public AddressList list(@AuthenticationPrincipal AuthenticatedUser user) {
        limits.read(user.id());
        return new AddressList(service.list(user.id()));
    }

    @Operation(
            summary = "Save an address (D15)",
            description =
                    "{kind: HOSTEL|HOME|OTHER, locationId, label?, hostel+room (HOSTEL) or"
                            + " house+street+city+state+pinCode (HOME, OTHER), landmark?,"
                            + " makeDefault?}. 201. The first address is the default. 400 invalid,"
                            + " 409 location-not-available, too-many-addresses, 429.")
    @PostMapping(path = ADDRESSES)
    public ResponseEntity<AddressView> create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody(required = false) AddressRequest body,
            HttpServletRequest request) {
        limits.write(user.id());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(
                        service.create(
                                user.id(),
                                body,
                                ClientIp.ofOrNull(request),
                                request.getHeader(HttpHeaders.USER_AGENT)));
    }

    @Operation(
            summary = "Edit an address or make it the default",
            description =
                    "The same fields as saving one, all replaced; or only {makeDefault: true}. 404"
                            + " if not yours or removed. 400, 409, 429.")
    @PatchMapping(path = ADDRESS)
    public AddressView change(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID addressId,
            @RequestBody(required = false) AddressRequest body,
            HttpServletRequest request) {
        limits.write(user.id());
        return service.change(
                user.id(),
                addressId,
                body,
                ClientIp.ofOrNull(request),
                request.getHeader(HttpHeaders.USER_AGENT));
    }

    @Operation(
            summary = "Remove an address",
            description =
                    "Archives it (bookings keep their copy). If it was the default, the oldest"
                            + " remaining address becomes the default. 204; 404 if not yours or"
                            + " removed already; 429.")
    @DeleteMapping(path = ADDRESS)
    public ResponseEntity<Void> archive(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID addressId,
            HttpServletRequest request) {
        limits.write(user.id());
        service.archive(
                user.id(),
                addressId,
                ClientIp.ofOrNull(request),
                request.getHeader(HttpHeaders.USER_AGENT));
        return ResponseEntity.noContent().build();
    }
}
