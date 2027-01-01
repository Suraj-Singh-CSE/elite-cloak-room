package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Every way the booking API and the expiry job change a status writes one timeline event (D2), in
 * the same transaction, with the right actor. The webhook's confirmation is covered in {@code
 * RazorpayWebhookTest}.
 */
class BookingTimelineTest extends BookingApiTestSupport {

    @Autowired private BookingStatusEventRepository timeline;

    private List<BookingStatusEvent> eventsOf(JsonNode booking) {
        return timeline.findForSystemByBookingId(UUID.fromString(id(booking)));
    }

    @Test
    void theStudentsChangesAreRecordedOneByOne() throws Exception {
        JsonNode priced = awaitingPayment();
        // Priced again while waiting for payment: back to DRAFT and forward again.
        clock.advance(Duration.ofMinutes(1));
        JsonNode again = ok(quote(priced), 200);
        // Changed while waiting for payment: back to DRAFT.
        clock.advance(Duration.ofMinutes(1));
        JsonNode changed = ok(patch(again, Map.of("customerNote", "Please call first")), 200);
        clock.advance(Duration.ofMinutes(1));
        ok(cancel(changed), 200);

        assertThat(eventsOf(priced))
                .extracting(
                        BookingStatusEvent::getFromStatus,
                        BookingStatusEvent::getToStatus,
                        BookingStatusEvent::getActor,
                        BookingStatusEvent::getNote)
                .containsExactly(
                        tuple(null, BookingStatus.DRAFT, StatusActor.STUDENT, null),
                        tuple(
                                BookingStatus.DRAFT,
                                BookingStatus.AWAITING_PAYMENT,
                                StatusActor.STUDENT,
                                null),
                        tuple(
                                BookingStatus.AWAITING_PAYMENT,
                                BookingStatus.DRAFT,
                                StatusActor.STUDENT,
                                "Priced again"),
                        tuple(
                                BookingStatus.DRAFT,
                                BookingStatus.AWAITING_PAYMENT,
                                StatusActor.STUDENT,
                                null),
                        tuple(
                                BookingStatus.AWAITING_PAYMENT,
                                BookingStatus.DRAFT,
                                StatusActor.STUDENT,
                                "Changed before payment"),
                        tuple(
                                BookingStatus.DRAFT,
                                BookingStatus.CANCELLED,
                                StatusActor.STUDENT,
                                null));
        List<BookingStatusEvent> events = eventsOf(priced);
        assertThat(events.getFirst().getOccurredAt())
                .isEqualTo(com.elitecloakroom.api.TestClockConfiguration.START);
        assertThat(events.getLast().getOccurredAt()).isEqualTo(clock.instant());
        // The order of the ids is the order of the changes.
        assertThat(events).extracting(BookingStatusEvent::getId).isSorted();
    }

    @Test
    void theExpiryJobRecordsItsChangesAsTheSystem() throws Exception {
        JsonNode priced = awaitingPayment();
        JsonNode draft = createDraft();
        clock.advance(Duration.ofMinutes(46));
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(1, 0));
        assertThat(eventsOf(priced).getLast())
                .extracting(
                        BookingStatusEvent::getFromStatus,
                        BookingStatusEvent::getToStatus,
                        BookingStatusEvent::getActor,
                        BookingStatusEvent::getNote)
                .containsExactly(
                        BookingStatus.AWAITING_PAYMENT,
                        BookingStatus.DRAFT,
                        StatusActor.SYSTEM,
                        "Price expired");

        clock.advance(Duration.ofDays(31));
        assertThat(expiry.run().draftsExpired()).isEqualTo(2);
        assertThat(eventsOf(draft))
                .extracting(BookingStatusEvent::getToStatus, BookingStatusEvent::getActor)
                .containsExactly(
                        tuple(BookingStatus.DRAFT, StatusActor.STUDENT),
                        tuple(BookingStatus.EXPIRED, StatusActor.SYSTEM));
        assertThat(eventsOf(draft).getLast().getNote()).isEqualTo("Draft left unused");
    }

    @Test
    void aRefusedChangeRecordsNothing() throws Exception {
        JsonNode draft = createDraft();
        // A draft without a pick-up cannot be priced: the quote is refused and rolled back.
        call("POST", "/api/v1/bookings/" + id(draft) + "/quote", Map.of("version", version(draft)));
        assertThat(eventsOf(draft)).hasSize(1);
        assertThat(reload(draft).getStatus()).isEqualTo(BookingStatus.DRAFT);
    }
}
