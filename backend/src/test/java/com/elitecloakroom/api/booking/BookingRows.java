package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

/** Makes users and bookings for the database tests of bookings, addresses and payments. */
public final class BookingRows {

    public static final String SETTINGS_VERSION = "a".repeat(64);

    private static final AtomicInteger PHONES = new AtomicInteger();

    private BookingRows() {}

    public static UserAccount user(UserAccountRepository users, Instant now) {
        String phone = "+9198765" + String.format("%05d", PHONES.incrementAndGet() % 100_000);
        return users.save(new UserAccount("Student", phone, now));
    }

    /** A new Basic draft of 60 days at LPU, with a random reference. */
    public static Booking draft(UserAccount owner, Instant now) {
        return new Booking(reference(), owner.getId(), BookingPlan.BASIC, "lpu", 60, now);
    }

    /** A booking priced at ₹858 with no discount, waiting for payment. */
    public static Booking awaitingPayment(UserAccount owner, Instant now) {
        Booking booking = draft(owner, now);
        booking.recordQuote(85_800, 0, SETTINGS_VERSION, now.plusSeconds(900), now);
        booking.moveTo(BookingStatus.AWAITING_PAYMENT, StatusActor.SYSTEM, now);
        return booking;
    }

    public static String reference() {
        return new BookingReferences(null).draw();
    }
}
