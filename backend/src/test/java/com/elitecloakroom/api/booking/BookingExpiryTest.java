package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@link BookingExpiry}: unpaid prices go back to DRAFT after the grace and give their places back,
 * old drafts expire, and running it twice or on several servers at once changes nothing more.
 */
class BookingExpiryTest extends BookingApiTestSupport {

    @Autowired private PlatformTransactionManager transactions;
    @Autowired private ApplicationContext context;

    /** The price of a booking priced at START expires at 10:30; the grace ends at 10:45. */
    private static final Duration PAST_GRACE = Duration.ofMinutes(46);

    private void insertPayment(JsonNode booking, String status) {
        boolean paid = !status.equals("CREATED");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        jdbc.sql(
                        "insert into payments (booking_id, provider_order_id, provider_payment_id,"
                                + " amount_paise, status, captured_at, created_at, updated_at) values (:booking,"
                                + " :order, :payment, 55900, :status, :captured, :now, :now)")
                .param("booking", UUID.fromString(id(booking)))
                .param("order", "order_T" + suffix)
                .param("payment", paid ? "pay_T" + suffix : null)
                .param("status", status)
                .param("now", java.sql.Timestamp.from(clock.instant()))
                .param(
                        "captured",
                        status.equals("CAPTURED") ? java.sql.Timestamp.from(clock.instant()) : null)
                .update();
    }

    @Test
    void anUnpaidPriceGoesBackToDraftAfterTheGraceAndReleasesItsPlaces() throws Exception {
        UUID address = saveAddress(token);
        JsonNode draft = createDraft();
        JsonNode filled =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "pickup", visit(FIRST_FREE, "morning", address),
                                        "return",
                                                visit(FIRST_FREE.plusDays(20), "midday", address))),
                        200);
        JsonNode priced = ok(quote(filled), 200);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);

        // Expired, but within the grace: a UPI payment may still arrive.
        clock.advance(Duration.ofMinutes(44));
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(0, 0));
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);

        clock.advance(Duration.ofMinutes(2));
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(1, 0));

        Booking stored = reload(priced);
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(stored.getQuoteExpiresAt()).isNull();
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
        assertThat(reserved("RETURN", FIRST_FREE.plusDays(20), "midday")).isZero();
        JsonNode audit = auditDetails("BOOKING_EXPIRED").getFirst();
        assertThat(audit.get("stage").asString()).isEqualTo("price");
        assertThat(audit.get("status").asString()).isEqualTo("DRAFT");
        assertThat(audit.get("placesReleased").asInt()).isEqualTo(2);

        // The student keeps what they filled in and prices it again with one click.
        token = accessToken(student);
        JsonNode current = ok(call("GET", "/api/v1/bookings/" + id(priced), null), 200);
        assertThat(current.get("status").asString()).isEqualTo("DRAFT");
        assertThat(current.get("return").get("date").asString())
                .isEqualTo(FIRST_FREE.plusDays(20).toString());
        JsonNode again = ok(quote(current), 200);
        assertThat(again.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
    }

    @Test
    void aPaymentOnItsWayKeepsTheBookingAndItsPlaces() throws Exception {
        JsonNode authorized = awaitingPayment();
        insertPayment(authorized, "AUTHORIZED");
        token = accessToken(otherStudent());
        JsonNode captured = awaitingPayment();
        insertPayment(captured, "CAPTURED");
        token = accessToken(otherStudent());
        JsonNode onlyAnOrder = awaitingPayment();
        insertPayment(onlyAnOrder, "CREATED");
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(3);

        clock.advance(PAST_GRACE);
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(1, 0));

        assertThat(reload(authorized).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reload(captured).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reload(onlyAnOrder).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(2);
    }

    @Test
    void oldDraftsExpireAndRecentOnesStay() throws Exception {
        JsonNode old = createDraft();
        clock.advance(Duration.ofDays(20));
        token = accessToken(student);
        JsonNode touched = createDraft();
        JsonNode oldTouchedLater = createDraft();
        clock.advance(Duration.ofDays(5));
        token = accessToken(student);
        ok(patch(oldTouchedLater, Map.of("draftStep", 2)), 200);

        clock.advance(Duration.ofDays(5).plusMinutes(1));
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(0, 1));

        assertThat(reload(old).getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(reload(touched).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(reload(oldTouchedLater).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(auditDetails("BOOKING_EXPIRED").getFirst().get("stage").asString())
                .isEqualTo("draft");

        // An expired draft is final for the student.
        token = accessToken(student);
        JsonNode view = ok(call("GET", "/api/v1/bookings/" + id(old), null), 200);
        assertProblem(patch(view, Map.of("draftStep", 2)), 409, "booking-not-editable");
    }

    @Test
    void runningTwiceChangesNothingMore() throws Exception {
        JsonNode first = awaitingPayment();
        token = accessToken(otherStudent());
        JsonNode second = awaitingPayment();
        // The second one was priced later and is still within its grace.
        jdbc.sql("update bookings set quote_expires_at = :at where id = :id")
                .param("at", java.sql.Timestamp.from(clock.instant().plus(Duration.ofHours(2))))
                .param("id", UUID.fromString(id(second)))
                .update();
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(2);

        clock.advance(PAST_GRACE);
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(1, 0));
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(0, 0));

        assertThat(reload(first).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(reload(second).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        // The second booking's place is still counted: nothing was released twice.
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
        assertThat(auditDetails("BOOKING_EXPIRED")).hasSize(1);
    }

    @Test
    void severalServersAtOnceExpireEachBookingOnce() throws Exception {
        List<JsonNode> priced = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            token = accessToken(otherStudent());
            priced.add(awaitingPayment());
        }
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(9);
        clock.advance(PAST_GRACE);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<BookingExpiry.Result>> runs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                runs.add(
                        pool.submit(
                                () -> {
                                    go.await();
                                    return expiry.run();
                                }));
            }
            go.countDown();
            int expired = 0;
            for (Future<BookingExpiry.Result> run : runs) {
                expired += run.get(30, TimeUnit.SECONDS).pricesExpired();
            }
            assertThat(expired).isEqualTo(9);
        } finally {
            pool.shutdownNow();
        }
        for (JsonNode booking : priced) {
            assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.DRAFT);
        }
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
        assertThat(auditDetails("BOOKING_EXPIRED")).hasSize(9);
    }

    @Test
    void aBookingLockedByAnotherTransactionIsSkippedNotWaitedFor() throws Exception {
        JsonNode priced = awaitingPayment();
        clock.advance(PAST_GRACE);

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder =
                    pool.submit(
                            () ->
                                    new TransactionTemplate(transactions)
                                            .executeWithoutResult(
                                                    status -> {
                                                        bookings.findForSystemByIdForUpdate(
                                                                UUID.fromString(id(priced)));
                                                        locked.countDown();
                                                        try {
                                                            release.await(30, TimeUnit.SECONDS);
                                                        } catch (InterruptedException stop) {
                                                            Thread.currentThread().interrupt();
                                                        }
                                                    }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(0, 0));
            assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);

            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(expiry.run()).isEqualTo(new BookingExpiry.Result(1, 0));
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
    }

    @Test
    void theScheduledJobIsOffInTheTests() {
        // Otherwise it would change bookings while the other tests look at them.
        assertThat(context.getBeansOfType(BookingExpiryJob.class)).isEmpty();
    }
}
