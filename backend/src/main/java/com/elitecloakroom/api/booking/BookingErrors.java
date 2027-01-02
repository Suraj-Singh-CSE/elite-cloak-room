package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.availability.SlotNotBookableException;
import com.elitecloakroom.api.availability.SlotState;
import com.elitecloakroom.api.pricing.PricingFailure;
import com.elitecloakroom.api.web.ApiRefusal;
import com.elitecloakroom.api.web.ErrorReason;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * The refusals of the booking addresses, with fixed texts. Every {@link PricingFailure}, calendar
 * refusal and state problem has one here; a refusal about a visit says which ({@code visit: PICKUP}
 * or {@code RETURN}).
 */
final class BookingErrors {

    private BookingErrors() {}

    static ApiRefusal changed() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.BOOKING_CHANGED,
                "The booking was changed in the meantime. Load it again.");
    }

    static ApiRefusal notEditable() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.BOOKING_NOT_EDITABLE,
                "This booking cannot be changed any more.");
    }

    static ApiRefusal notCancellable() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.BOOKING_NOT_CANCELLABLE,
                "This booking cannot be cancelled here. Contact support.");
    }

    static ApiRefusal paymentInProgress() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.PAYMENT_IN_PROGRESS,
                "A payment of this booking is already being processed.");
    }

    static ApiRefusal planNotAvailable() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.PLAN_NOT_AVAILABLE,
                "This plan is not available yet. Choose the Basic plan.");
    }

    static ApiRefusal locationNotAvailable() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.LOCATION_NOT_AVAILABLE,
                "We do not serve this place yet.");
    }

    static ApiRefusal tooManyDrafts() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.TOO_MANY_DRAFTS,
                "You have too many unfinished bookings. Finish or cancel one first.");
    }

    static ApiRefusal addressNotFound() {
        return ApiRefusal.of(
                HttpStatus.NOT_FOUND,
                ErrorReason.ADDRESS_NOT_FOUND,
                "This address is not one of your saved addresses.");
    }

    static ApiRefusal addOnNotAvailable() {
        return ApiRefusal.of(
                HttpStatus.BAD_REQUEST,
                ErrorReason.ADD_ON_NOT_AVAILABLE,
                "One of the add-ons is not available.");
    }

    static ApiRefusal packingNotAvailable() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.PACKING_NOT_AVAILABLE,
                "The packing service is not available right now.");
    }

    static ApiRefusal pickupRequired() {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.PICKUP_REQUIRED,
                "Choose the pick-up date, time slot and address first.");
    }

    static ApiRefusal slotFull(VisitKind kind) {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.SLOT_FULL,
                "Sorry, this time slot just got full. Please pick another slot.",
                Map.of("visit", kind.name()));
    }

    /** A calendar state that does not allow a booking ({@link SlotState#isOpen()} is false). */
    static ApiRefusal slot(VisitKind kind, SlotState state) {
        return switch (state) {
            case PAST -> slotPast(kind);
            case OUTSIDE_WINDOW -> slotOutsideWindow(kind);
            case CLOSED -> slotClosed(kind);
            case TOO_SOON -> slotTooSoon(kind);
            case AVAILABLE, FULL ->
                    throw new IllegalArgumentException("The calendar allows " + state);
        };
    }

    static ApiRefusal slot(VisitKind kind, SlotNotBookableException.Refusal refusal) {
        return switch (refusal) {
            case UNKNOWN_SLOT -> ApiRefusal.invalid(field(kind) + ".slotId", "is not a time slot");
            case PAST -> slotPast(kind);
            case OUTSIDE_WINDOW -> slotOutsideWindow(kind);
            case CLOSED -> slotClosed(kind);
            case TOO_SOON -> slotTooSoon(kind);
        };
    }

    /** What the pricing engine refused, as an answer. */
    static ApiRefusal pricing(PricingFailure failure) {
        return switch (failure) {
            case PLAN_NOT_AVAILABLE -> planNotAvailable();
            case UNKNOWN_LOCATION, LOCATION_NOT_LIVE -> locationNotAvailable();
            case UNKNOWN_ITEM, NOT_AN_ADD_ON -> addOnNotAvailable();
            case QUANTITY_OUT_OF_RANGE ->
                    ApiRefusal.invalid("addOns", "quantities must be 1 to 20");
            case PACKING_NOT_AVAILABLE -> packingNotAvailable();
            case EXTRA_WEEKS_OUT_OF_RANGE ->
                    ApiRefusal.invalid("return.extraWeeks", "is more than the storage allows");
            case PICKUP_DATE_IN_PAST -> slotPast(VisitKind.PICKUP);
            case PICKUP_DATE_TOO_SOON -> slotTooSoon(VisitKind.PICKUP);
            case REFERRAL_NOT_AVAILABLE -> ApiRefusal.invalid("referral", "is not available");
        };
    }

    /** The name of the field of a visit in a request. */
    static String field(VisitKind kind) {
        return kind == VisitKind.PICKUP ? "pickup" : "return";
    }

    private static ApiRefusal slotPast(VisitKind kind) {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.SLOT_PAST,
                "This date or time slot has passed. Choose another one.",
                Map.of("visit", kind.name()));
    }

    private static ApiRefusal slotOutsideWindow(VisitKind kind) {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.SLOT_OUTSIDE_WINDOW,
                "This date cannot be booked. Choose another one.",
                Map.of("visit", kind.name()));
    }

    private static ApiRefusal slotClosed(VisitKind kind) {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.SLOT_CLOSED,
                "We do not visit on this date. Choose another one.",
                Map.of("visit", kind.name()));
    }

    private static ApiRefusal slotTooSoon(VisitKind kind) {
        return ApiRefusal.of(
                HttpStatus.CONFLICT,
                ErrorReason.SLOT_TOO_SOON,
                "This date or time slot is too soon. Choose a later one.",
                Map.of("visit", kind.name()));
    }
}
