package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.address.Address;
import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.address.AddressLines;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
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

/**
 * The pick-up or the return of a booking: a row of {@code visits}, at most one of each kind per
 * booking. A booking whose student chose "Decide later" (C4) has no return yet.
 *
 * <p>The address is a copy made when the visit is planned, so the history never changes when the
 * student edits or archives a saved address. {@code addressId} only says where the copy came from
 * and becomes {@code null} if that address is deleted.
 *
 * <p>Reserving the time slot is not done here: see {@link VisitSlotCounterRepository}.
 */
@Entity
@Table(name = "visits")
public class Visit {

    @Id private UUID id;

    /** Null until the row is stored. */
    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private UUID bookingId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private VisitKind kind;

    @Column(nullable = false)
    private LocalDate visitDate;

    @Column(nullable = false)
    private String slotId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VisitStatus status;

    private UUID addressId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AddressKind addressKind;

    @Column(nullable = false)
    private String locationId;

    @Embedded private AddressLines address;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    /** For Hibernate only. */
    protected Visit() {}

    /**
     * A scheduled visit at a copy of a saved address.
     *
     * @param visitDate the local date in Asia/Kolkata ({@code business.timeZone})
     * @param slotId an id of {@code visits.timeSlots} in settings.json, such as {@code morning}
     */
    public static Visit atSavedAddress(
            UUID bookingId,
            VisitKind kind,
            LocalDate visitDate,
            String slotId,
            Address saved,
            Instant now) {
        return new Visit(
                bookingId,
                kind,
                visitDate,
                slotId,
                saved.getId(),
                saved.getKind(),
                saved.getLocationId(),
                saved.getLines(),
                now);
    }

    /** A scheduled visit at an address typed for this booking only, without saving it. */
    public static Visit atAddress(
            UUID bookingId,
            VisitKind kind,
            LocalDate visitDate,
            String slotId,
            AddressKind addressKind,
            String locationId,
            AddressLines address,
            Instant now) {
        return new Visit(
                bookingId, kind, visitDate, slotId, null, addressKind, locationId, address, now);
    }

    private Visit(
            UUID bookingId,
            VisitKind kind,
            LocalDate visitDate,
            String slotId,
            UUID addressId,
            AddressKind addressKind,
            String locationId,
            AddressLines address,
            Instant now) {
        this.id = UUID.randomUUID();
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.visitDate = Objects.requireNonNull(visitDate, "visitDate");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.status = VisitStatus.SCHEDULED;
        this.addressId = addressId;
        this.addressKind = Objects.requireNonNull(addressKind, "addressKind");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.address = Objects.requireNonNull(address, "address").copy();
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /** Moves the visit to another date or slot. Release and reserve the slots around it. */
    public void reschedule(LocalDate visitDate, String slotId, Instant now) {
        requireScheduled();
        this.visitDate = Objects.requireNonNull(visitDate, "visitDate");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        touch(now);
    }

    /**
     * Plans the visit at another saved address: a new copy of its text, kind and location. The
     * booking API calls it only while the booking is a draft.
     */
    public void changeAddress(Address saved, Instant now) {
        requireScheduled();
        this.addressId = saved.getId();
        this.addressKind = saved.getKind();
        this.locationId = saved.getLocationId();
        this.address = saved.getLines();
        touch(now);
    }

    public void changeStatus(VisitStatus status, Instant now) {
        requireScheduled();
        this.status = Objects.requireNonNull(status, "status");
        touch(now);
    }

    private void requireScheduled() {
        if (status != VisitStatus.SCHEDULED) {
            throw new IllegalStateException("The visit is " + status);
        }
    }

    private void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public VisitKind getKind() {
        return kind;
    }

    public LocalDate getVisitDate() {
        return visitDate;
    }

    public String getSlotId() {
        return slotId;
    }

    public VisitStatus getStatus() {
        return status;
    }

    /** The saved address the copy came from, or {@code null}. */
    public UUID getAddressId() {
        return addressId;
    }

    public AddressKind getAddressKind() {
        return addressKind;
    }

    public String getLocationId() {
        return locationId;
    }

    /** A copy of the address text as it was when the visit was planned. */
    public AddressLines getAddress() {
        return address.copy();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /** IDs only: the address is personal data. */
    @Override
    public String toString() {
        return "Visit[id=" + id + ", bookingId=" + bookingId + ", kind=" + kind + "]";
    }
}
