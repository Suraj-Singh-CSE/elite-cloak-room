package com.elitecloakroom.api.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingItem;
import com.elitecloakroom.api.booking.BookingItemRepository;
import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Support issues (D13): ownership of the booking and the item, the texts, the references. */
@SpringBootTest
class SupportIssuesTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    @Autowired private SupportIssues supportIssues;
    @Autowired private SupportIssueRepository issues;
    @Autowired private BookingRepository bookings;
    @Autowired private BookingItemRepository items;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    private UserAccount asha;
    private UserAccount ravi;
    private Booking ashasBooking;
    private Booking ravisBooking;

    @BeforeEach
    void createBookings() {
        TestDatabase.deleteAllRows(jdbc);
        asha = BookingRows.user(users, NOW);
        ravi = BookingRows.user(users, NOW);
        ashasBooking = bookings.save(BookingRows.draft(asha, NOW));
        ravisBooking = bookings.save(BookingRows.draft(ravi, NOW));
        items.save(
                new BookingItem(
                        ashasBooking.getId(),
                        "trolley-bag",
                        BookingItemSource.PLAN_INCLUDED,
                        1,
                        0));
    }

    private SupportIssue raise(UserAccount who, UUID bookingId, String itemId) {
        return supportIssues.raise(
                who.getId(),
                bookingId,
                itemId,
                IssueCategory.DAMAGED_ITEM,
                "Damaged · Trolley bag",
                "There's a deep scratch on the front.\nOne wheel is loose.",
                null,
                null);
    }

    @Test
    void raisesAnIssueOnTheStudentsOwnBookingAndItem() {
        SupportIssue issue = raise(asha, ashasBooking.getId(), "trolley-bag");
        assertThat(issue.getReference()).matches("ISS-[0-9A-HJKMNP-TV-Z]{8}");
        assertThat(issue.getStatus()).isEqualTo(IssueStatus.OPEN);

        SupportIssue found = issues.findByIdAndUserId(issue.getId(), asha.getId()).orElseThrow();
        assertThat(found.getMessage()).contains("\n");
        assertThat(found.getItemId()).isEqualTo("trolley-bag");
        assertThat(issues.findByReferenceAndUserId(issue.getReference(), asha.getId()))
                .contains(found);
        assertThat(issues.findByUserIdOrderByCreatedAtDescIdDesc(asha.getId(), Limit.of(10)))
                .containsExactly(found);
        assertThat(
                        issues.findByUserIdAndBookingIdOrderByCreatedAtDescIdDesc(
                                asha.getId(), ashasBooking.getId()))
                .containsExactly(found);
        assertThat(found.toString()).doesNotContain("scratch");

        // Another student finds nothing.
        assertThat(issues.findByIdAndUserId(issue.getId(), ravi.getId())).isEmpty();
        assertThat(issues.findByReferenceAndUserId(issue.getReference(), ravi.getId())).isEmpty();
        assertThat(issues.findByUserIdOrderByCreatedAtDescIdDesc(ravi.getId(), Limit.of(10)))
                .isEmpty();

        // A general question has no booking; the whole booking has no item.
        assertThat(raise(asha, null, null).getBookingId()).isNull();
        assertThat(raise(asha, ashasBooking.getId(), null).getItemId()).isNull();
        assertThat(
                        jdbc.sql("select count(*) from audit_events where type = 'ISSUE_CREATED'")
                                .query(Integer.class)
                                .single())
                .isEqualTo(3);
    }

    @Test
    void anotherStudentsBookingOrAnItemNotStoredIsNotFound() {
        assertThatThrownBy(() -> raise(asha, ravisBooking.getId(), null))
                .isInstanceOf(SupportIssues.NotFoundException.class);
        assertThatThrownBy(() -> raise(asha, UUID.randomUUID(), null))
                .isInstanceOf(SupportIssues.NotFoundException.class);
        assertThatThrownBy(() -> raise(asha, ashasBooking.getId(), "cycle"))
                .isInstanceOf(SupportIssues.NotFoundException.class);
        assertThatThrownBy(() -> raise(asha, null, "trolley-bag"))
                .isInstanceOf(SupportIssues.NotFoundException.class);
        assertThat(jdbc.sql("select count(*) from support_issues").query(Integer.class).single())
                .isZero();
    }

    @Test
    void theDatabaseRefusesAnIssueOnAnotherStudentsBooking() {
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into support_issues (reference, user_id,"
                                                        + " booking_id, category, subject, message)"
                                                        + " values ('ISS-0000AAAA', ?, ?, 'OTHER',"
                                                        + " 's', 'm')")
                                        .params(asha.getId(), ravisBooking.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("support_issues_booking_fkey");
    }

    @Test
    void followsTheTableOfStatuses() {
        SupportIssue issue = raise(asha, ashasBooking.getId(), null);
        SupportIssue working = supportIssues.moveForSystem(issue.getId(), IssueStatus.IN_PROGRESS);
        assertThat(working.getResolvedAt()).isNull();
        SupportIssue resolved = supportIssues.moveForSystem(issue.getId(), IssueStatus.RESOLVED);
        assertThat(resolved.getResolvedAt()).isNotNull();
        SupportIssue reopened = supportIssues.moveForSystem(issue.getId(), IssueStatus.OPEN);
        assertThat(reopened.getResolvedAt()).isNull();
        supportIssues.moveForSystem(issue.getId(), IssueStatus.CLOSED);
        assertThatThrownBy(() -> supportIssues.moveForSystem(issue.getId(), IssueStatus.OPEN))
                .isInstanceOf(IllegalStateException.class);
        assertThat(
                        jdbc.sql("select count(*) from audit_events where type = 'ISSUE_UPDATED'")
                                .query(Integer.class)
                                .single())
                .isEqualTo(4);
    }

    @Test
    void referencesHaveTheirFormat() {
        SupportIssueReferences references =
                new SupportIssueReferences(issues, new SplittableRandom(7));
        for (int i = 0; i < 200; i++) {
            String reference = references.draw();
            assertThat(reference).matches("ISS-[0-9A-HJKMNP-TV-Z]{8}");
            assertThat(SupportIssueReferences.isValid(reference)).isTrue();
        }
        for (String bad :
                List.of("ISS-0000000", "ISS-0000000I", "iss-00000000", "ECR-00000000", "")) {
            assertThat(SupportIssueReferences.isValid(bad)).as(bad).isFalse();
        }
        assertThat(SupportIssueReferences.isValid(null)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    reference = 'ISS-1234'                             | support_issues_reference_check
                    reference = 'ISS-0000000O'                         | support_issues_reference_check
                    category = 'LOST'                                  | support_issues_category_check
                    status = 'WAITING'                                 | support_issues_status_check
                    status = 'RESOLVED'                                | support_issues_resolved_check
                    resolved_at = created_at                           | support_issues_resolved_check
                    subject = ''                                       | support_issues_subject_check
                    subject = repeat('s', 121)                         | support_issues_subject_check
                    subject = concat('a', chr(10), 'b')                | support_issues_subject_check
                    message = repeat('m', 2001)                        | support_issues_message_check
                    message = concat('Bell', chr(7), 'x')              | support_issues_message_check
                    message = ' padded'                                | support_issues_message_check
                    item_id = 'Trolley Bag'                            | support_issues_item_id_check
                    booking_id = NULL, item_id = 'cycle'               | support_issues_item_booking_check
                    updated_at = created_at - interval '1 second'      | support_issues_updated_at_check
                    """)
    void refusesIssuesThatBreakTheRules(String set, String constraint) {
        raise(asha, ashasBooking.getId(), null);
        assertThatThrownBy(() -> jdbc.sql("update support_issues set " + set).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void acceptsALongMessageWithLineBreaks() {
        raise(asha, ashasBooking.getId(), null);
        String message = ("Line\r\n").repeat(300) + "End";
        assertThat(jdbc.sql("update support_issues set message = ?").param(message).update())
                .isEqualTo(1);
    }

    @Test
    void aUserWithIssuesCannotBeDeleted() {
        // Carol has no booking: only her issue keeps her row.
        UserAccount carol = BookingRows.user(users, NOW);
        raise(carol, null, null);
        assertThatThrownBy(
                        () ->
                                jdbc.sql("delete from users where id = ?")
                                        .param(carol.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
