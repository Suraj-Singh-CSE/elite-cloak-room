package com.elitecloakroom.api.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A booking: a row of {@code bookings}. Read it for a student only with the owner-scoped methods of
 * {@link BookingRepository}.
 *
 * <p>The status changes only through {@link #moveTo} and {@link #cancel}, which follow the table of
 * {@link BookingStatus}. Every change, and the making of the booking, also records a {@link
 * BookingStatusEvent} (the timeline of D2) that {@link BookingRepository#save} stores in the same
 * transaction; a deferred trigger of the database refuses the commit if a status changed without
 * its event, for instance when the booking was left to Hibernate's dirty checking instead of being
 * saved. The details and the price can change only while the booking is a {@link
 * BookingStatus#DRAFT}; to change a booking that waits for payment, move it back to DRAFT and price
 * it again.
 *
 * <p>The price columns are a snapshot worked out by the server (part 3.1) and stored with {@link
 * #recordQuote}; the lines behind them are {@link BookingPriceLine}s. Nothing here works out a
 * price.
 */
@Entity
@Table(name = "bookings")
public class Booking {

    public static final String CURRENCY = "INR";

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    @Id private UUID id;

    /** Optimistic locking: an update of an older copy fails. Null until the row is stored. */
    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private String reference;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private BookingPlan plan;

    @Column(nullable = false)
    private String locationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingStatus status;

    private Integer draftStep;

    @Column(nullable = false)
    private int storageDays;

    @Column(nullable = false)
    private int extraWeeks;

    @Column(nullable = false)
    private boolean packing;

    @Column(nullable = false)
    private boolean whatsappUpdates;

    private String customerNote;

    @Column(nullable = false)
    private long subtotalPaise;

    @Column(nullable = false)
    private long discountPaise;

    @Column(nullable = false)
    private long totalPaise;

    @Column(nullable = false, updatable = false)
    private String currency;

    private Instant quoteExpiresAt;

    private String settingsVersion;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant confirmedAt;

    private Instant cancelledAt;

    private String cancelReason;

    /** Status changes not stored yet; {@link BookingSavingImpl} takes them when it saves. */
    @Transient private final List<BookingStatusEvent> pendingStatusEvents = new ArrayList<>();

    /** For Hibernate only. */
    protected Booking() {}

    /**
     * A new {@link BookingStatus#DRAFT} without a price, made by the student. Its first timeline
     * event (no status → DRAFT) is stored with it.
     *
     * @param reference from {@link BookingReferences#newReference()}
     * @param locationId an id of {@code locations} in settings.json, such as {@code lpu}
     * @param storageDays the days of storage of the plan ({@code storage.includedDays})
     */
    public Booking(
            String reference,
            UUID userId,
            BookingPlan plan,
            String locationId,
            int storageDays,
            Instant now) {
        if (!BookingReferences.isValid(reference)) {
            throw new IllegalArgumentException("Not a booking reference");
        }
        this.id = UUID.randomUUID();
        this.reference = reference;
        this.userId = Objects.requireNonNull(userId, "userId");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.storageDays = storageDays;
        this.status = BookingStatus.DRAFT;
        this.currency = CURRENCY;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
        record(null, BookingStatus.DRAFT, StatusActor.STUDENT, null, now);
    }

    // --- Details, while a draft -----------------------------------------------------------------

    /**
     * @param extraWeeks 0 or more; the highest number ({@code storage.maxExtraWeeks}) is checked by
     *     the caller
     */
    public void changeStorage(int extraWeeks, Instant now) {
        requireDraft("change its storage");
        if (extraWeeks < 0) {
            throw new IllegalArgumentException("extraWeeks must be 0 or more");
        }
        this.extraWeeks = extraWeeks;
        touch(now);
    }

    public void changePacking(boolean packing, Instant now) {
        requireDraft("change its packing");
        this.packing = packing;
        touch(now);
    }

    public void changeLocation(String locationId, Instant now) {
        requireDraft("change its location");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        touch(now);
    }

    public void changeWhatsappUpdates(boolean whatsappUpdates, Instant now) {
        requireDraft("change its WhatsApp updates");
        this.whatsappUpdates = whatsappUpdates;
        touch(now);
    }

    /** The optional note for the team (C2), or {@code null}. */
    public void changeCustomerNote(String customerNote, Instant now) {
        requireDraft("change its note");
        this.customerNote = customerNote;
        touch(now);
    }

    /** The step of the booking flow (1 to 5) to resume a draft at (C9). */
    public void changeDraftStep(int step, Instant now) {
        requireDraft("change its step");
        if (step < 1 || step > 5) {
            throw new IllegalArgumentException("step must be from 1 to 5");
        }
        this.draftStep = step;
        touch(now);
    }

    // --- Price -----------------------------------------------------------------------------------

    /**
     * Stores the price worked out by the server. The total is the subtotal minus the discount.
     *
     * @param settingsVersion SHA-256 of the settings used, in lower-case hex
     * @param expiresAt until when the price may be paid
     */
    public void recordQuote(
            long subtotalPaise,
            long discountPaise,
            String settingsVersion,
            Instant expiresAt,
            Instant now) {
        requireDraft("be priced");
        if (subtotalPaise < 0 || discountPaise < 0 || discountPaise > subtotalPaise) {
            throw new IllegalArgumentException("The amounts of a price are not consistent");
        }
        if (settingsVersion == null || !SHA256_HEX.matcher(settingsVersion).matches()) {
            throw new IllegalArgumentException("settingsVersion must be a SHA-256 in hex");
        }
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("A price must expire after now");
        }
        this.subtotalPaise = subtotalPaise;
        this.discountPaise = discountPaise;
        this.totalPaise = subtotalPaise - discountPaise;
        this.settingsVersion = settingsVersion;
        this.quoteExpiresAt = expiresAt;
        touch(now);
    }

    public boolean hasQuote() {
        return settingsVersion != null && quoteExpiresAt != null;
    }

    // --- Status ----------------------------------------------------------------------------------

    /**
     * Changes the status along the table of {@link BookingStatus}. Going to {@link
     * BookingStatus#AWAITING_PAYMENT} needs a price; going back to {@link BookingStatus#DRAFT}
     * drops its expiry, so it must be priced again. Use {@link #cancel} to cancel. Records the
     * change for the timeline; save the booking with {@link BookingRepository#save} in the same
     * transaction.
     *
     * @param actor who makes the change
     * @throws BookingTransitionException if the table does not allow the change
     */
    public void moveTo(BookingStatus target, StatusActor actor, Instant now) {
        moveTo(target, actor, null, now);
    }

    /**
     * The same, with a short note for the timeline.
     *
     * @param note a short text written in the code, such as {@code Price expired}, never personal
     *     data; or {@code null}
     */
    public void moveTo(BookingStatus target, StatusActor actor, String note, Instant now) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(actor, "actor");
        if (target == BookingStatus.CANCELLED) {
            throw new IllegalArgumentException(
                    "Use cancel(reason, actor, now) to cancel a booking");
        }
        status.checkMoveTo(target);
        if (target == BookingStatus.AWAITING_PAYMENT && !hasQuote()) {
            throw new BookingTransitionException(status, "wait for payment without a price");
        }
        // Made before anything changes: a refused note leaves the booking as it was.
        BookingStatusEvent event = new BookingStatusEvent(id, status, target, actor, note, now);
        switch (target) {
            case DRAFT -> this.quoteExpiresAt = null;
            case CONFIRMED -> this.confirmedAt = now;
            default -> {}
        }
        pendingStatusEvents.add(event);
        this.status = target;
        touch(now);
    }

    /**
     * Cancels the booking if the table allows it. Refunds are not done here.
     *
     * @param reason a short reason written in the code or by staff, or {@code null}
     * @param actor who cancels
     * @throws BookingTransitionException if the booking cannot be cancelled any more
     */
    public void cancel(String reason, StatusActor actor, Instant now) {
        Objects.requireNonNull(actor, "actor");
        status.checkMoveTo(BookingStatus.CANCELLED);
        record(status, BookingStatus.CANCELLED, actor, null, Objects.requireNonNull(now, "now"));
        this.status = BookingStatus.CANCELLED;
        this.cancelledAt = Objects.requireNonNull(now, "now");
        this.cancelReason = reason;
        touch(now);
    }

    private void record(
            BookingStatus from, BookingStatus to, StatusActor actor, String note, Instant now) {
        pendingStatusEvents.add(new BookingStatusEvent(id, from, to, actor, note, now));
    }

    /** The status changes not stored yet, in order. */
    List<BookingStatusEvent> pendingStatusEvents() {
        return List.copyOf(pendingStatusEvents);
    }

    /** Hands the changes not stored yet to the caller, which stores them, and forgets them. */
    List<BookingStatusEvent> takePendingStatusEvents() {
        List<BookingStatusEvent> taken = List.copyOf(pendingStatusEvents);
        pendingStatusEvents.clear();
        return taken;
    }

    private void requireDraft(String what) {
        if (status != BookingStatus.DRAFT) {
            throw new BookingTransitionException(status, what);
        }
    }

    private void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    // --- Getters ---------------------------------------------------------------------------------

    public UUID getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    /** The Booking ID shown to the student, such as {@code ECR-7K3M9QXD}. */
    public String getReference() {
        return reference;
    }

    public UUID getUserId() {
        return userId;
    }

    public BookingPlan getPlan() {
        return plan;
    }

    public String getLocationId() {
        return locationId;
    }

    public BookingStatus getStatus() {
        return status;
    }

    /** The step to resume a draft at, or {@code null}. */
    public Integer getDraftStep() {
        return draftStep;
    }

    public int getStorageDays() {
        return storageDays;
    }

    public int getExtraWeeks() {
        return extraWeeks;
    }

    public boolean hasPacking() {
        return packing;
    }

    public boolean wantsWhatsappUpdates() {
        return whatsappUpdates;
    }

    public String getCustomerNote() {
        return customerNote;
    }

    public long getSubtotalPaise() {
        return subtotalPaise;
    }

    public long getDiscountPaise() {
        return discountPaise;
    }

    public long getTotalPaise() {
        return totalPaise;
    }

    public String getCurrency() {
        return currency;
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

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Booking that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** IDs and the status only, never the note or the owner's details. */
    @Override
    public String toString() {
        return "Booking[id=" + id + ", userId=" + userId + ", status=" + status + "]";
    }
}
