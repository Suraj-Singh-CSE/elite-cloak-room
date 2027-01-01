package com.elitecloakroom.api.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Extra money on a booking that is paid already: a row of {@code booking_charges}. More weeks of
 * storage (D4, {@link ChargeKind#EXTEND_STORAGE}) or a return after the end of storage (D3, {@link
 * ChargeKind#RETURN_CHANGE}, with its new date and slot). Read it for a student only with the
 * owner-scoped methods of {@link BookingChargeRepository}.
 *
 * <p>The amount is worked out by the server (part 4.2) and its lines are {@link
 * BookingChargeLine}s; nothing here works out a price. A charge starts {@link
 * ChargeStatus#PENDING_PAYMENT} and ends once: {@link #markPaid} (only from the signed webhook),
 * {@link #cancel} or {@link #expire}. The booking itself changes only when the charge is paid.
 */
@Entity
@Table(name = "booking_charges")
public class BookingCharge {

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern SETTINGS_ID = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*");

    @Id private UUID id;

    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private UUID bookingId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ChargeKind kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChargeStatus status;

    @Column(nullable = false, updatable = false)
    private int extraWeeks;

    @Column(nullable = false, updatable = false)
    private long amountPaise;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Column(updatable = false)
    private LocalDate returnDate;

    @Column(updatable = false)
    private String returnSlotId;

    @Column(nullable = false, updatable = false)
    private Instant quoteExpiresAt;

    @Column(nullable = false, updatable = false)
    private String settingsVersion;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant paidAt;

    /** For Hibernate only. */
    protected BookingCharge() {}

    private BookingCharge(
            UUID bookingId,
            ChargeKind kind,
            int extraWeeks,
            long amountPaise,
            LocalDate returnDate,
            String returnSlotId,
            String settingsVersion,
            Instant expiresAt,
            Instant now) {
        if (extraWeeks < 1) {
            throw new IllegalArgumentException("A charge adds at least one week");
        }
        if (amountPaise <= 0) {
            throw new IllegalArgumentException("A charge must be more than 0");
        }
        if (settingsVersion == null || !SHA256_HEX.matcher(settingsVersion).matches()) {
            throw new IllegalArgumentException("settingsVersion must be a SHA-256 in hex");
        }
        Objects.requireNonNull(now, "now");
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("A price must expire after now");
        }
        this.id = UUID.randomUUID();
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.kind = kind;
        this.status = ChargeStatus.PENDING_PAYMENT;
        this.extraWeeks = extraWeeks;
        this.amountPaise = amountPaise;
        this.currency = Booking.CURRENCY;
        this.returnDate = returnDate;
        this.returnSlotId = returnSlotId;
        this.settingsVersion = settingsVersion;
        this.quoteExpiresAt = expiresAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * More weeks of storage (D4).
     *
     * @param extraWeeks 1 or more; the highest number ({@code storage.maxExtraWeeks}) is checked by
     *     the caller
     * @param amountPaise the sum of the lines worked out by the server
     */
    public static BookingCharge extendStorage(
            UUID bookingId,
            int extraWeeks,
            long amountPaise,
            String settingsVersion,
            Instant expiresAt,
            Instant now) {
        return new BookingCharge(
                bookingId,
                ChargeKind.EXTEND_STORAGE,
                extraWeeks,
                amountPaise,
                null,
                null,
                settingsVersion,
                expiresAt,
                now);
    }

    /**
     * A return after the end of storage (D3): the weeks it adds, and the date and slot that the
     * return visit gets once the charge is paid.
     *
     * @param returnSlotId an id of {@code visits.timeSlots} in settings.json, checked by the caller
     */
    public static BookingCharge returnChange(
            UUID bookingId,
            int extraWeeks,
            long amountPaise,
            LocalDate returnDate,
            String returnSlotId,
            String settingsVersion,
            Instant expiresAt,
            Instant now) {
        Objects.requireNonNull(returnDate, "returnDate");
        if (returnSlotId == null || !SETTINGS_ID.matcher(returnSlotId).matches()) {
            throw new IllegalArgumentException("returnSlotId must be an id of settings.json");
        }
        return new BookingCharge(
                bookingId,
                ChargeKind.RETURN_CHANGE,
                extraWeeks,
                amountPaise,
                returnDate,
                returnSlotId,
                settingsVersion,
                expiresAt,
                now);
    }

    /** From the signed webhook only: the money was taken. */
    public void markPaid(Instant now) {
        requirePending("be paid");
        this.status = ChargeStatus.PAID;
        this.paidAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    /** Given up by the student, or replaced by a newer charge. */
    public void cancel(Instant now) {
        requirePending("be cancelled");
        this.status = ChargeStatus.CANCELLED;
        touch(now);
    }

    /** Not paid in time. */
    public void expire(Instant now) {
        requirePending("expire");
        this.status = ChargeStatus.EXPIRED;
        touch(now);
    }

    private void requirePending(String what) {
        if (status != ChargeStatus.PENDING_PAYMENT) {
            throw new IllegalStateException("A charge in " + status + " cannot " + what);
        }
    }

    private void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public ChargeKind getKind() {
        return kind;
    }

    public ChargeStatus getStatus() {
        return status;
    }

    public int getExtraWeeks() {
        return extraWeeks;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public String getCurrency() {
        return currency;
    }

    /** The new return date, for {@link ChargeKind#RETURN_CHANGE} only; else {@code null}. */
    public LocalDate getReturnDate() {
        return returnDate;
    }

    /** The new return slot, for {@link ChargeKind#RETURN_CHANGE} only; else {@code null}. */
    public String getReturnSlotId() {
        return returnSlotId;
    }

    public Instant getQuoteExpiresAt() {
        return quoteExpiresAt;
    }

    public String getSettingsVersion() {
        return settingsVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof BookingCharge that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "BookingCharge[id="
                + id
                + ", bookingId="
                + bookingId
                + ", kind="
                + kind
                + ", status="
                + status
                + "]";
    }
}
