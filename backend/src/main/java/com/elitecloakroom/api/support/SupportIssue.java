package com.elitecloakroom.api.support;

import jakarta.persistence.Column;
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
 * A problem a student raised (D13): a row of {@code support_issues}. Made by {@link
 * SupportIssues#raise}, which checks that the booking and the item are the student's; the database
 * checks the booking too (a foreign key on the booking and the user). Read it for a student only
 * with the owner-scoped methods of {@link SupportIssueRepository}.
 *
 * <p>Photos are not stored in Phase 4; they wait for the private photo storage of the Staff app.
 */
@Entity
@Table(name = "support_issues")
public class SupportIssue {

    @Id private UUID id;

    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private String reference;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Column(updatable = false)
    private UUID bookingId;

    @Column(updatable = false)
    private String itemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private IssueCategory category;

    @Column(nullable = false, updatable = false)
    private String subject;

    @Column(nullable = false, updatable = false)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IssueStatus status;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant resolvedAt;

    /** For Hibernate only. */
    protected SupportIssue() {}

    SupportIssue(
            String reference,
            UUID userId,
            UUID bookingId,
            String itemId,
            IssueCategory category,
            String subject,
            String message,
            Instant now) {
        if (!SupportIssueReferences.isValid(reference)) {
            throw new IllegalArgumentException("Not an issue reference");
        }
        if (itemId != null && bookingId == null) {
            throw new IllegalArgumentException("An item needs its booking");
        }
        this.id = UUID.randomUUID();
        this.reference = reference;
        this.userId = Objects.requireNonNull(userId, "userId");
        this.bookingId = bookingId;
        this.itemId = itemId;
        this.category = Objects.requireNonNull(category, "category");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.message = Objects.requireNonNull(message, "message");
        this.status = IssueStatus.OPEN;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * @throws IllegalStateException if {@link IssueStatus} does not allow the change
     */
    public void moveTo(IssueStatus target, Instant now) {
        if (!status.canMoveTo(target)) {
            throw new IllegalStateException("An issue cannot go from " + status + " to " + target);
        }
        this.status = target;
        this.resolvedAt = target.isSettled() ? Objects.requireNonNull(now, "now") : null;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    /** The Issue ID shown to the student, such as {@code ISS-7K3M9QXD}. */
    public String getReference() {
        return reference;
    }

    public UUID getUserId() {
        return userId;
    }

    /** The booking concerned, or {@code null}. */
    public UUID getBookingId() {
        return bookingId;
    }

    /** The item of settings.json concerned, or {@code null} for the whole booking. */
    public String getItemId() {
        return itemId;
    }

    public IssueCategory getCategory() {
        return category;
    }

    public String getSubject() {
        return subject;
    }

    public String getMessage() {
        return message;
    }

    public IssueStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SupportIssue that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** IDs and the status only, never what the student wrote. */
    @Override
    public String toString() {
        return "SupportIssue[id=" + id + ", userId=" + userId + ", status=" + status + "]";
    }
}
