package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.elitecloakroom.api.address.Address;
import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.address.AddressLines;
import com.elitecloakroom.api.address.AddressRepository;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Items, price lines, visits and slot counters of a booking. */
@SpringBootTest
class BookingDetailsRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final LocalDate PICK_UP_DAY = LocalDate.parse("2027-05-15");

    @Autowired private BookingRepository bookings;
    @Autowired private BookingItemRepository items;
    @Autowired private BookingPriceLineRepository lines;
    @Autowired private VisitRepository visits;
    @Autowired private VisitSlotCounterRepository counters;
    @Autowired private AddressRepository addresses;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    private UserAccount asha;
    private UserAccount ravi;
    private Booking booking;

    @BeforeEach
    void createBooking() {
        TestDatabase.deleteAllRows(jdbc);
        asha = BookingRows.user(users, NOW);
        ravi = BookingRows.user(users, NOW);
        booking = bookings.save(BookingRows.draft(asha, NOW));
    }

    // --- Items -----------------------------------------------------------------------------------

    @Test
    void storesItemsAndShowsThemOnlyToTheOwner() {
        items.saveAll(
                List.of(
                        new BookingItem(
                                booking.getId(), "cycle", BookingItemSource.ADD_ON, 1, 29_900),
                        new BookingItem(
                                booking.getId(), "pillow", BookingItemSource.PLAN_INCLUDED, 2, 0),
                        new BookingItem(
                                booking.getId(),
                                "medium-box",
                                BookingItemSource.PLAN_INCLUDED,
                                1,
                                0),
                        // The same item may be in the plan and be an add-on as well.
                        new BookingItem(
                                booking.getId(),
                                "medium-box",
                                BookingItemSource.ADD_ON,
                                2,
                                14_900)));

        List<BookingItem> found = items.findByBookingIdForOwner(booking.getId(), asha.getId());
        assertThat(found)
                .extracting(BookingItem::getItemId, BookingItem::getSource)
                .containsExactly(
                        tuple("medium-box", BookingItemSource.PLAN_INCLUDED),
                        tuple("pillow", BookingItemSource.PLAN_INCLUDED),
                        tuple("cycle", BookingItemSource.ADD_ON),
                        tuple("medium-box", BookingItemSource.ADD_ON));
        assertThat(found.get(2).getUnitPricePaise()).isEqualTo(29_900);
        assertThat(items.findByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();
        assertThat(items.findForSystemByBookingId(booking.getId())).hasSize(4);

        assertThat(items.deleteByBookingId(booking.getId())).isEqualTo(4);
        assertThat(items.findForSystemByBookingId(booking.getId())).isEmpty();
    }

    @Test
    void refusesTheSameItemTwiceFromTheSameSource() {
        items.save(new BookingItem(booking.getId(), "cycle", BookingItemSource.ADD_ON, 1, 29_900));
        assertThatThrownBy(
                        () ->
                                items.save(
                                        new BookingItem(
                                                booking.getId(),
                                                "cycle",
                                                BookingItemSource.ADD_ON,
                                                2,
                                                29_900)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("booking_items_booking_item_source_key");
    }

    /** Each line: item id, source, quantity, unit price, constraint. */
    @ParameterizedTest
    @CsvSource({
        "cycle, ADD_ON, 0, 29900, booking_items_quantity_check",
        "cycle, ADD_ON, 21, 29900, booking_items_quantity_check",
        "cycle, ADD_ON, 1, -1, booking_items_unit_price_paise_check",
        "pillow, PLAN_INCLUDED, 1, 100, booking_items_included_price_check",
        "Cycle, ADD_ON, 1, 29900, booking_items_item_id_check",
        "cycle bag, ADD_ON, 1, 29900, booking_items_item_id_check"
    })
    void refusesItemsThatBreakTheRules(
            String itemId, BookingItemSource source, int quantity, long unit, String constraint) {
        BookingItem item = new BookingItem(booking.getId(), itemId, source, quantity, unit);
        assertThatThrownBy(() -> items.save(item))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void acceptsUpToTwentyOfAnItem() {
        items.save(new BookingItem(booking.getId(), "cycle", BookingItemSource.ADD_ON, 20, 29_900));
        assertThat(items.findForSystemByBookingId(booking.getId())).hasSize(1);
    }

    // --- Price lines -----------------------------------------------------------------------------

    @Test
    void storesTheBreakdownOfTheReviewStep() {
        lines.saveAll(
                List.of(
                        new BookingPriceLine(
                                booking.getId(),
                                0,
                                PriceLineKind.PLAN,
                                "Basic Plan · 60 days",
                                1,
                                55_900),
                        new BookingPriceLine(
                                booking.getId(), 1, PriceLineKind.ADD_ON, "Cycle", 1, 29_900),
                        new BookingPriceLine(
                                booking.getId(),
                                2,
                                PriceLineKind.VISITS,
                                "Pick-up & drop-off",
                                1,
                                0),
                        new BookingPriceLine(
                                booking.getId(),
                                3,
                                PriceLineKind.EXTRA_WEEKS,
                                "Extra weeks",
                                2,
                                14_900),
                        new BookingPriceLine(
                                booking.getId(),
                                4,
                                PriceLineKind.DISCOUNT_EARLY_BIRD,
                                "Early-bird discount",
                                1,
                                -11_560)));

        List<BookingPriceLine> found = lines.findByBookingIdForOwner(booking.getId(), asha.getId());
        assertThat(found).extracting(BookingPriceLine::getPosition).containsExactly(0, 1, 2, 3, 4);
        assertThat(found.get(3).getAmountPaise()).isEqualTo(29_800);
        assertThat(found.get(4).getAmountPaise()).isEqualTo(-11_560);
        assertThat(found.getFirst().getLabel()).isEqualTo("Basic Plan · 60 days");
        assertThat(lines.findByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();
        assertThat(lines.deleteByBookingId(booking.getId())).isEqualTo(5);
    }

    /** Each line: kind, quantity, unit, amount, constraint. */
    @ParameterizedTest
    @CsvSource({
        "DISCOUNT_EARLY_BIRD, 1, 1000, 1000, booking_price_lines_sign_check",
        "DISCOUNT_REFERRAL, 1, 0, 0, booking_price_lines_sign_check",
        "ADD_ON, 1, -100, -100, booking_price_lines_sign_check",
        "PLAN, 1, -55900, -55900, booking_price_lines_sign_check",
        "SAME_DAY_FEE, 1, -9900, -9900, booking_price_lines_sign_check",
        "ADD_ON, 2, 100, 100, booking_price_lines_amount_check",
        "VISITS, 1, 9900, 9900, booking_price_lines_visits_check",
        "ADD_ON, 0, 100, 0, booking_price_lines_quantity_check",
        "FREE_MONEY, 1, 100, 100, booking_price_lines_kind_check"
    })
    void refusesLinesThatBreakTheRules(
            String kind, int quantity, long unit, long amount, String constraint) {
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into booking_price_lines (booking_id,"
                                                        + " position, kind, label, quantity,"
                                                        + " unit_paise, amount_paise) values (?, 0,"
                                                        + " ?, 'Line', ?, ?, ?)")
                                        .params(booking.getId(), kind, quantity, unit, amount)
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void refusesTwoLinesInOnePlaceOrAnEmptyLabel() {
        lines.save(
                new BookingPriceLine(booking.getId(), 0, PriceLineKind.PLAN, "Basic", 1, 55_900));
        assertThatThrownBy(
                        () ->
                                lines.save(
                                        new BookingPriceLine(
                                                booking.getId(),
                                                0,
                                                PriceLineKind.PACKING,
                                                "Packing",
                                                1,
                                                19_900)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("booking_price_lines_booking_position_key");
        assertThatThrownBy(
                        () ->
                                lines.save(
                                        new BookingPriceLine(
                                                booking.getId(),
                                                1,
                                                PriceLineKind.PACKING,
                                                " ",
                                                1,
                                                0)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("booking_price_lines_label_check");
    }

    // --- Visits ----------------------------------------------------------------------------------

    @Test
    void keepsACopyOfTheAddressWhenTheSavedOneChangesOrGoes() {
        Address saved =
                addresses.save(
                        new Address(
                                asha.getId(),
                                AddressKind.HOSTEL,
                                "lpu",
                                AddressLines.hostel("BH-4", "512", null),
                                null,
                                NOW));
        visits.save(
                Visit.atSavedAddress(
                        booking.getId(), VisitKind.PICKUP, PICK_UP_DAY, "midday", saved, NOW));

        // The student moves to another room: the booking still says where the pick-up was.
        Address edited = addresses.findByIdAndUserId(saved.getId(), asha.getId()).orElseThrow();
        edited.change(
                AddressKind.HOSTEL, "lpu", AddressLines.hostel("BH-6", "218", null), null, NOW);
        addresses.save(edited);
        Visit visit = visits.findByBookingIdForOwner(booking.getId(), asha.getId()).getFirst();
        assertThat(visit.getAddress().getHostel()).isEqualTo("BH-4");
        assertThat(visit.getAddress().getRoom()).isEqualTo("512");
        assertThat(visit.getAddressId()).isEqualTo(saved.getId());
        assertThat(visit.getVisitDate()).isEqualTo(PICK_UP_DAY);
        assertThat(visit.getSlotId()).isEqualTo("midday");
        assertThat(visit.getStatus()).isEqualTo(VisitStatus.SCHEDULED);

        // Even if the saved address row is deleted, the copy stays and only the link goes.
        jdbc.sql("delete from addresses where id = ?").param(saved.getId()).update();
        Visit afterDelete = visits.findForSystemByBookingId(booking.getId()).getFirst();
        assertThat(afterDelete.getAddressId()).isNull();
        assertThat(afterDelete.getAddress().getHostel()).isEqualTo("BH-4");
        assertThat(afterDelete.toString()).doesNotContain("BH-4", "512");
    }

    @Test
    void allowsOnePickUpAndOneReturnPerBooking() {
        AddressLines room = AddressLines.hostel("BH-4", "512", null);
        visits.save(visit(VisitKind.PICKUP, room));
        visits.save(visit(VisitKind.RETURN, room));
        assertThat(visits.findByBookingIdForOwner(booking.getId(), asha.getId()))
                .extracting(Visit::getKind)
                .containsExactly(VisitKind.PICKUP, VisitKind.RETURN);
        assertThat(visits.findByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();

        assertThatThrownBy(() -> visits.save(visit(VisitKind.PICKUP, room)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visits_booking_kind_key");
    }

    @Test
    void checksTheCopiedAddressLikeASavedOne() {
        AddressLines noPinCode =
                AddressLines.home(
                        "Flat 4B", "Model Town Road", null, "Phagwara", "Punjab", "14441");
        assertThatThrownBy(() -> visits.save(visitAt(AddressKind.HOME, noPinCode)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visits_pin_code_check");
        AddressLines hostelWithoutRoom = AddressLines.home("x", "y", null, "c", "s", "144411");
        assertThatThrownBy(() -> visits.save(visitAt(AddressKind.HOSTEL, hostelWithoutRoom)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visits_address_fields_check");
        visits.save(visit(VisitKind.PICKUP, AddressLines.hostel("BH-4", "512", null)));
        assertThatThrownBy(() -> jdbc.sql("update visits set slot_id = 'Morning'").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visits_slot_id_check");
        assertThatThrownBy(() -> jdbc.sql("update visits set status = 'LATE'").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visits_status_check");
    }

    @Test
    void isDeletedWithItsBooking() {
        visits.save(visit(VisitKind.PICKUP, AddressLines.hostel("BH-4", "512", null)));
        items.save(new BookingItem(booking.getId(), "cycle", BookingItemSource.ADD_ON, 1, 29_900));
        lines.save(
                new BookingPriceLine(booking.getId(), 0, PriceLineKind.PLAN, "Basic", 1, 55_900));
        jdbc.sql("delete from bookings where id = ?").param(booking.getId()).update();
        for (String table : List.of("visits", "booking_items", "booking_price_lines")) {
            assertThat(jdbc.sql("select count(*) from " + table).query(Long.class).single())
                    .as(table)
                    .isZero();
        }
    }

    // --- Slot counters ---------------------------------------------------------------------------

    @Test
    void reservesASlotUpToItsCapacityAndNeverBelowZero() {
        int capacity = 3;
        for (int i = 0; i < capacity; i++) {
            assertThat(counters.reserve(VisitKind.PICKUP, PICK_UP_DAY, "midday", capacity, NOW))
                    .isTrue();
        }
        assertThat(counters.reserve(VisitKind.PICKUP, PICK_UP_DAY, "midday", capacity, NOW))
                .isFalse();
        // Returns, other slots and other days are counted apart.
        assertThat(counters.reserve(VisitKind.RETURN, PICK_UP_DAY, "midday", capacity, NOW))
                .isTrue();
        assertThat(counters.reserve(VisitKind.PICKUP, PICK_UP_DAY, "morning", capacity, NOW))
                .isTrue();
        assertThat(reserved(VisitKind.PICKUP, "midday")).isEqualTo(3);

        for (int i = 0; i < capacity; i++) {
            assertThat(counters.release(VisitKind.PICKUP, PICK_UP_DAY, "midday", NOW)).isTrue();
        }
        assertThat(counters.release(VisitKind.PICKUP, PICK_UP_DAY, "midday", NOW)).isFalse();
        assertThat(counters.release(VisitKind.PICKUP, PICK_UP_DAY, "evening", NOW)).isFalse();
        assertThat(reserved(VisitKind.PICKUP, "midday")).isZero();

        assertThatThrownBy(() -> jdbc.sql("update visit_slot_counters set reserved = -1").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visit_slot_counters_reserved_check");
        assertThatThrownBy(() -> counters.reserve(VisitKind.PICKUP, PICK_UP_DAY, "Midday", 3, NOW))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("visit_slot_counters_slot_id_check");
    }

    @Test
    void givesTheLastPlacesToExactlyAsManyStudentsAsThereAreWhenTheyTryAtOnce() throws Exception {
        int capacity = 3;
        int students = 12;
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(students)) {
            List<Future<Boolean>> tries = new ArrayList<>();
            for (int i = 0; i < students; i++) {
                tries.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return counters.reserve(
                                            VisitKind.PICKUP,
                                            PICK_UP_DAY,
                                            "evening",
                                            capacity,
                                            NOW);
                                }));
            }
            start.countDown();
            int taken = 0;
            for (var attempt : tries) {
                taken += attempt.get() ? 1 : 0;
            }
            assertThat(taken).isEqualTo(capacity);
        }
        assertThat(reserved(VisitKind.PICKUP, "evening")).isEqualTo(capacity);
    }

    private int reserved(VisitKind kind, String slotId) {
        return counters.findById(new VisitSlotCounter.Key(kind, PICK_UP_DAY, slotId))
                .orElseThrow()
                .getReserved();
    }

    private Visit visit(VisitKind kind, AddressLines address) {
        return Visit.atAddress(
                booking.getId(),
                kind,
                PICK_UP_DAY,
                "midday",
                AddressKind.HOSTEL,
                "lpu",
                address,
                NOW);
    }

    private Visit visitAt(AddressKind kind, AddressLines address) {
        return Visit.atAddress(
                booking.getId(),
                VisitKind.PICKUP,
                PICK_UP_DAY,
                "midday",
                kind,
                "lpu",
                address,
                NOW);
    }
}
