package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.address.AddressLines;
import com.elitecloakroom.api.payment.PaymentMethod;
import com.elitecloakroom.api.payment.PaymentStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the booking addresses answer and accept. Requests carry choices only: no amount, total or
 * discount is ever read from one (an extra field is ignored), and every price comes from the
 * server's {@code PricingEngine}.
 */
public final class BookingViews {

    private BookingViews() {}

    // --- Requests --------------------------------------------------------------------------------

    /**
     * Starts a booking (C1).
     *
     * @param plan {@code BASIC}; {@code GROUP} and {@code CUSTOM} answer 409 plan-not-available
     * @param locationId an id of {@code locations} in settings.json, such as {@code lpu}
     * @param resumeDraft give back the newest draft of the same plan and location instead of making
     *     a new one, if there is one
     */
    public record CreateRequest(String plan, String locationId, Boolean resumeDraft) {}

    /**
     * A pick-up or a dated return: all three fields, at a saved address of the caller.
     *
     * @param date {@code YYYY-MM-DD} in Asia/Kolkata
     */
    public record VisitChoice(String date, String slotId, UUID addressId) {}

    /**
     * The return (C4): either a date, slot and address, or {@code decideLater: true} with the extra
     * weeks chosen by hand (0 when left out). With a date, the extra weeks follow from it.
     */
    public record ReturnChoice(
            String date, String slotId, UUID addressId, Boolean decideLater, Integer extraWeeks) {}

    /**
     * Changes a draft (C2–C4). Every field is optional except {@code version}; a field left out is
     * not changed.
     *
     * @param version the {@code version} of the booking the client last read
     * @param addOns item id to quantity (1 to 20) on top of the plan; replaces the add-ons as a
     *     whole, and a quantity of 0 removes one
     * @param customerNote the note for the team; an empty text removes it
     * @param draftStep the step to resume at, 1 to 5
     */
    public record PatchRequest(
            Long version,
            Map<String, Integer> addOns,
            Boolean packing,
            String customerNote,
            Boolean whatsappUpdates,
            Integer draftStep,
            VisitChoice pickup,
            @JsonProperty("return") ReturnChoice returnChoice) {

        /** The note is the student's text: never in a log. */
        @Override
        public String toString() {
            return "PatchRequest[hidden]";
        }
    }

    /** Pricing and cancelling take the version the client last read, like a change. */
    public record VersionRequest(Long version) {}

    // --- Answers ---------------------------------------------------------------------------------

    /** An item the booking stores: from the plan ({@code PLAN_INCLUDED}) or an add-on. */
    public record ItemView(String itemId, BookingItemSource source, int quantity) {}

    /** The copy of the address that the visit keeps. */
    public record AddressText(
            AddressKind kind,
            String locationId,
            String hostel,
            String room,
            String house,
            String street,
            String landmark,
            String city,
            String state,
            String pinCode) {

        static AddressText of(AddressKind kind, String locationId, AddressLines lines) {
            return new AddressText(
                    kind,
                    locationId,
                    lines.getHostel(),
                    lines.getRoom(),
                    lines.getHouse(),
                    lines.getStreet(),
                    lines.getLandmark(),
                    lines.getCity(),
                    lines.getState(),
                    lines.getPinCode());
        }
    }

    /**
     * A pick-up or a return, with the copy of its address.
     *
     * @param start when the slot starts, in Asia/Kolkata
     * @param addressId the saved address the copy came from, or null
     */
    public record VisitView(
            VisitKind kind,
            LocalDate date,
            String slotId,
            @JsonFormat(pattern = "HH:mm") LocalTime start,
            @JsonFormat(pattern = "HH:mm") LocalTime end,
            VisitStatus status,
            UUID addressId,
            AddressText address) {}

    /** A line of the price worked out by the server (C5, D16). */
    public record PriceLineView(
            PriceLineKind kind, String label, int quantity, long unitPaise, long amountPaise) {}

    /**
     * The newest payment of the booking, for C6: no Razorpay id, signature or key.
     *
     * @param method the kind only ({@code UPI}, {@code CARD}, ...), once known
     */
    public record PaymentView(
            PaymentStatus status,
            PaymentMethod method,
            long amountPaise,
            long refundedPaise,
            Instant capturedAt) {}

    /**
     * A booking as C2–C6 and C9 show it.
     *
     * @param version send it back with every change, price or cancel
     * @param includedUntil the last included storage day, once a pick-up date is chosen
     * @param addOns item id to quantity, the add-ons only
     * @param returnVisit {@code null} while there is none ("Decide later")
     * @param priceLines empty for a draft: a draft has no price yet (the website shows an
     *     estimate); set from the moment the booking is priced
     * @param totalPaise {@code null} for a draft, like the other amounts
     * @param quoteExpiresAt until when the price may be paid; {@code null} for a draft
     * @param payment the newest payment, or {@code null}
     */
    public record BookingView(
            UUID id,
            String reference,
            long version,
            BookingStatus status,
            BookingPlan plan,
            String locationId,
            Integer draftStep,
            int storageDays,
            LocalDate includedUntil,
            int extraWeeks,
            boolean packing,
            boolean whatsappUpdates,
            String customerNote,
            List<ItemView> items,
            Map<String, Integer> addOns,
            VisitView pickup,
            @JsonProperty("return") VisitView returnVisit,
            List<PriceLineView> priceLines,
            Long subtotalPaise,
            Long discountPaise,
            Long totalPaise,
            String currency,
            Instant quoteExpiresAt,
            PaymentView payment,
            Instant createdAt,
            Instant updatedAt,
            Instant confirmedAt,
            Instant cancelledAt) {

        /** The note and the address are the student's data: never in a log. */
        @Override
        public String toString() {
            return "BookingView[id=" + id + ", status=" + status + "]";
        }
    }

    /** One booking in the list (C9, "My bookings"). */
    public record BookingSummary(
            UUID id,
            String reference,
            long version,
            BookingStatus status,
            BookingPlan plan,
            String locationId,
            Integer draftStep,
            LocalDate pickupDate,
            String pickupSlotId,
            Long totalPaise,
            Instant quoteExpiresAt,
            Instant createdAt,
            Instant updatedAt) {}

    /**
     * A page of the list, the newest first.
     *
     * @param nextBefore pass it as {@code before} for the next page; {@code null} on the last one
     */
    public record BookingPage(List<BookingSummary> bookings, UUID nextBefore) {}
}
