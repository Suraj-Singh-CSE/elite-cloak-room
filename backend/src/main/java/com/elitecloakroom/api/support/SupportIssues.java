package com.elitecloakroom.api.support;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.BookingItem;
import com.elitecloakroom.api.booking.BookingItemRepository;
import com.elitecloakroom.api.booking.BookingRepository;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Raises and changes support issues (D13). The API of part 4.4 validates the texts (length, no
 * control characters) before calling; the database checks them again.
 *
 * <p>The booking of an issue must be the student's own. That is checked here with the owner-scoped
 * {@link BookingRepository#findByIdAndUserId} (a booking of someone else is "not found", the same
 * as one that does not exist), and again by the database: {@code support_issues_booking_fkey}
 * points at {@code bookings (id, user_id)}, so even a bug here cannot tie an issue to another
 * student's booking. The item must be one the booking stores; only the code can check that, as
 * items live in {@code booking_items} by booking, item and source.
 */
@Service
public class SupportIssues {

    /** The booking or the item is not the student's. */
    public static class NotFoundException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        NotFoundException(String message) {
            super(message);
        }
    }

    private final SupportIssueRepository issues;
    private final SupportIssueReferences references;
    private final BookingRepository bookings;
    private final BookingItemRepository items;
    private final AuditLog audit;
    private final Clock clock;

    SupportIssues(
            SupportIssueRepository issues,
            SupportIssueReferences references,
            BookingRepository bookings,
            BookingItemRepository items,
            AuditLog audit,
            Clock clock) {
        this.issues = issues;
        this.references = references;
        this.bookings = bookings;
        this.items = items;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Stores a new issue of this user.
     *
     * @param bookingId a booking of the user, or {@code null} for a general question
     * @param itemId an item the booking stores, or {@code null} for the whole booking
     * @throws NotFoundException if the booking is not the user's or does not store the item
     */
    @Transactional
    public SupportIssue raise(
            UUID userId,
            UUID bookingId,
            String itemId,
            IssueCategory category,
            String subject,
            String message,
            InetAddress ip,
            String userAgent) {
        Instant now = clock.instant();
        if (bookingId != null) {
            bookings.findByIdAndUserId(bookingId, userId)
                    .orElseThrow(() -> new NotFoundException("No such booking"));
            if (itemId != null
                    && items.findByBookingIdForOwner(bookingId, userId).stream()
                            .map(BookingItem::getItemId)
                            .noneMatch(itemId::equals)) {
                throw new NotFoundException("The booking does not store this item");
            }
        } else if (itemId != null) {
            throw new NotFoundException("An item needs its booking");
        }
        SupportIssue issue =
                issues.save(
                        new SupportIssue(
                                references.newReference(),
                                userId,
                                bookingId,
                                itemId,
                                category,
                                subject,
                                message,
                                now));
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("issueId", issue.getId());
        detail.put("category", category);
        if (bookingId != null) {
            detail.put("bookingId", bookingId);
        }
        audit.record(AuditEventType.ISSUE_CREATED, userId, ip, userAgent, detail);
        return issue;
    }

    /**
     * Changes the status, for staff (later) or the server. Never with an id from a student.
     *
     * @throws IllegalStateException if {@link IssueStatus} does not allow the change
     */
    @Transactional
    public SupportIssue moveForSystem(UUID issueId, IssueStatus target) {
        Instant now = clock.instant();
        SupportIssue issue = issues.findForSystemByIdForUpdate(issueId).orElseThrow();
        IssueStatus before = issue.getStatus();
        issue.moveTo(target, now);
        SupportIssue saved = issues.save(issue);
        audit.record(
                AuditEventType.ISSUE_UPDATED,
                issue.getUserId(),
                null,
                null,
                Map.of("issueId", issueId, "from", before, "to", target));
        return saved;
    }
}
