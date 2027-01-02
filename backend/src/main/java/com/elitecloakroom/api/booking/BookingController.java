package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.booking.BookingViews.BookingPage;
import com.elitecloakroom.api.booking.BookingViews.BookingView;
import com.elitecloakroom.api.booking.BookingViews.CreateRequest;
import com.elitecloakroom.api.booking.BookingViews.PatchRequest;
import com.elitecloakroom.api.booking.BookingViews.VersionRequest;
import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.web.ApiRefusal;
import com.elitecloakroom.api.web.ClientIp;
import com.elitecloakroom.api.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The booking flow (C1–C6, C9). Every address needs an access token ({@code SecurityConfiguration}
 * opens none of them) and works only on the caller's own bookings: another student's booking
 * answers 404 exactly like a missing one. Requests carry choices, never amounts.
 */
@RestController
@Tag(name = "Booking")
public class BookingController {

    public static final String BOOKINGS = "/api/v1/bookings";
    public static final String BOOKING = "/api/v1/bookings/{bookingId}";
    public static final String QUOTE = "/api/v1/bookings/{bookingId}/quote";
    public static final String CANCEL = "/api/v1/bookings/{bookingId}/cancel";

    static final int DEFAULT_PAGE = 20;

    private final BookingService service;
    private final StudentRateLimits limits;

    BookingController(BookingService service, StudentRateLimits limits) {
        this.service = service;
        this.limits = limits;
    }

    @Operation(
            summary = "Start a booking (C1)",
            description =
                    "{plan: BASIC, locationId, resumeDraft?}. 201 a new DRAFT at step 1 with the"
                            + " items of the plan; 200 the newest open draft of the same plan and"
                            + " location with resumeDraft: true. 400 invalid, 409"
                            + " plan-not-available, location-not-available, too-many-drafts, 429.")
    @PostMapping(path = BOOKINGS)
    public ResponseEntity<BookingView> create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody(required = false) CreateRequest body,
            HttpServletRequest request) {
        limits.write(user.id());
        BookingService.Created created =
                service.create(
                        user.id(),
                        body,
                        ClientIp.ofOrNull(request),
                        request.getHeader(HttpHeaders.USER_AGENT));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .contentType(MediaType.APPLICATION_JSON)
                .body(created.booking());
    }

    @Operation(
            summary = "My bookings, the newest first",
            description =
                    "limit 1 to 50 (20), before = nextBefore of the previous page. 400 invalid,"
                            + " 429.")
    @GetMapping(path = BOOKINGS)
    public BookingPage list(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(name = "limit", required = false) String limit,
            @RequestParam(name = "before", required = false) String before) {
        limits.read(user.id());
        return service.list(user.id(), limit(limit), uuid("before", before));
    }

    @Operation(summary = "One of my bookings (C5, C6)", description = "404 if not yours. 429.")
    @GetMapping(path = BOOKING)
    public BookingView get(
            @AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID bookingId) {
        limits.read(user.id());
        return service.get(user.id(), bookingId);
    }

    @Operation(
            summary = "Change a draft (C2–C4)",
            description =
                    "{version, addOns?, packing?, customerNote?, whatsappUpdates?, draftStep?,"
                            + " pickup?: {date, slotId, addressId}, return?: {date, slotId,"
                            + " addressId} | {decideLater: true, extraWeeks?}}. A booking waiting"
                            + " for payment goes back to DRAFT and releases its places. 400"
                            + " invalid, add-on-not-available; 404; 409 booking-changed,"
                            + " booking-not-editable, payment-in-progress, packing-not-available,"
                            + " pickup-required, slot-*, location-not-available; 404"
                            + " address-not-found; 429.")
    @PatchMapping(path = BOOKING)
    public BookingView change(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID bookingId,
            @RequestBody(required = false) PatchRequest body,
            HttpServletRequest request) {
        limits.write(user.id());
        return service.change(
                user.id(),
                bookingId,
                body,
                ClientIp.ofOrNull(request),
                request.getHeader(HttpHeaders.USER_AGENT));
    }

    @Operation(
            summary = "Price the booking and hold its places (C5)",
            description =
                    "{version}. The only way to AWAITING_PAYMENT: the server prices the booking and"
                            + " reserves its pick-up (and return) slots, or changes nothing. 404;"
                            + " 409 booking-changed, booking-not-editable, payment-in-progress,"
                            + " pickup-required, slot-full, slot-*, plan-not-available,"
                            + " location-not-available, packing-not-available; 400; 429.")
    @PostMapping(path = QUOTE)
    public BookingView quote(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID bookingId,
            @RequestBody(required = false) VersionRequest body,
            HttpServletRequest request) {
        limits.write(user.id());
        return service.quote(
                user.id(),
                bookingId,
                body == null ? null : body.version(),
                ClientIp.ofOrNull(request),
                request.getHeader(HttpHeaders.USER_AGENT));
    }

    @Operation(
            summary = "Cancel a draft or an unpaid booking",
            description =
                    "{version}. DRAFT and AWAITING_PAYMENT only; the places are released. A paid"
                            + " booking: 409 booking-not-cancellable (Phase 4). 404; 409"
                            + " booking-changed, payment-in-progress; 429.")
    @PostMapping(path = CANCEL)
    public BookingView cancel(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID bookingId,
            @RequestBody(required = false) VersionRequest body,
            HttpServletRequest request) {
        limits.write(user.id());
        return service.cancel(
                user.id(),
                bookingId,
                body == null ? null : body.version(),
                ClientIp.ofOrNull(request),
                request.getHeader(HttpHeaders.USER_AGENT));
    }

    /** Should not happen (the row is locked while it changes), but must never be a 500. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> changedMeanwhile(
            ObjectOptimisticLockingFailureException conflict, HttpServletRequest request) {
        return Problems.answer(BookingErrors.changed(), request);
    }

    private static int limit(String value) {
        if (value == null || value.isEmpty()) {
            return DEFAULT_PAGE;
        }
        try {
            int limit = Integer.parseInt(value);
            if (limit >= 1 && limit <= BookingService.MAX_PAGE) {
                return limit;
            }
        } catch (NumberFormatException notANumber) {
            // answered below
        }
        throw ApiRefusal.invalid("limit", "must be from 1 to " + BookingService.MAX_PAGE);
    }

    private static UUID uuid(String field, String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException notAnId) {
            throw ApiRefusal.invalid(field, "is not a booking");
        }
    }
}
