package com.elitecloakroom.api.address;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An address a student saved (D15): a row of {@code addresses}. Read it for a student only with the
 * owner-scoped methods of {@link AddressRepository}.
 *
 * <p>An address that a booking used is {@linkplain #archive archived}, not deleted. Visits keep
 * their own copy of the text, so editing or archiving never changes a booking.
 */
@Entity
@Table(name = "addresses")
public class Address {

    @Id private UUID id;

    /** Null until the row is stored, which is how Spring Data tells a new row from an old one. */
    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AddressKind kind;

    private String label;

    @Column(nullable = false)
    private String locationId;

    @Embedded private AddressLines lines;

    @Column(nullable = false)
    private boolean isDefault;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant archivedAt;

    /** For Hibernate only. */
    protected Address() {}

    /**
     * A new address that is not the default. Make it the default with {@link
     * AddressRepository#clearDefault} and then {@link #makeDefault}.
     *
     * @param locationId an id of {@code locations} in settings.json, such as {@code lpu}
     * @param label an optional short name, or {@code null}
     */
    public Address(
            UUID userId,
            AddressKind kind,
            String locationId,
            AddressLines lines,
            String label,
            Instant now) {
        this.id = UUID.randomUUID();
        this.userId = Objects.requireNonNull(userId, "userId");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.lines = Objects.requireNonNull(lines, "lines").copy();
        this.label = label;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /** Replaces the kind, the location, the text and the label. */
    public void change(
            AddressKind kind, String locationId, AddressLines lines, String label, Instant now) {
        requireNotArchived();
        this.kind = Objects.requireNonNull(kind, "kind");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.lines = Objects.requireNonNull(lines, "lines").copy();
        this.label = label;
        touch(now);
    }

    /**
     * Makes this the default address. Clear the old default first ({@link
     * AddressRepository#clearDefault}): the database allows one per user.
     */
    public void makeDefault(Instant now) {
        requireNotArchived();
        this.isDefault = true;
        touch(now);
    }

    public void clearDefault(Instant now) {
        this.isDefault = false;
        touch(now);
    }

    /** Removes the address for the student, but keeps the row for the bookings that used it. */
    public void archive(Instant now) {
        requireNotArchived();
        this.isDefault = false;
        this.archivedAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    private void requireNotArchived() {
        if (archivedAt != null) {
            throw new IllegalStateException("The address is archived");
        }
    }

    private void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public AddressKind getKind() {
        return kind;
    }

    public String getLabel() {
        return label;
    }

    public String getLocationId() {
        return locationId;
    }

    /** A copy of the text. */
    public AddressLines getLines() {
        return lines.copy();
    }

    public boolean isDefault() {
        return isDefault;
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Address that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** IDs only: the address is personal data. */
    @Override
    public String toString() {
        return "Address[id=" + id + ", userId=" + userId + "]";
    }
}
