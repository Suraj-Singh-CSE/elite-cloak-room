package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.address.AddressLines;
import com.elitecloakroom.api.booking.HandoverCodes.Check;
import com.elitecloakroom.api.booking.HandoverCodes.HandoverCode;
import com.elitecloakroom.api.booking.HandoverCodes.State;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestClockConfiguration.class)
class HandoverCodesTest {

    @Autowired private HandoverCodes handoverCodes;
    @Autowired private BookingRepository bookings;
    @Autowired private VisitRepository visits;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;
    @Autowired private MutableClock clock;

    private UserAccount asha;
    private UserAccount ravi;
    private Visit pickup;

    @BeforeEach
    void createAPaidBookingWithAPickUp() {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(TestClockConfiguration.START);
        asha = BookingRows.user(users, clock.instant());
        ravi = BookingRows.user(users, clock.instant());
        pickup = paidVisit(asha);
    }

    private Visit paidVisit(UserAccount owner) {
        Booking booking = BookingRows.awaitingPayment(owner, clock.instant());
        booking.moveTo(BookingStatus.CONFIRMED, StatusActor.WEBHOOK, clock.instant());
        bookings.save(booking);
        return visits.save(
                Visit.atAddress(
                        booking.getId(),
                        VisitKind.PICKUP,
                        LocalDate.of(2027, 1, 5),
                        "morning",
                        AddressKind.HOSTEL,
                        "lpu",
                        AddressLines.hostel("BH-4", "512", null),
                        clock.instant()));
    }

    private Map<String, Object> row() {
        return jdbc.sql("select * from visit_handover_codes where visit_id = ?")
                .param(pickup.getId())
                .query()
                .singleRow();
    }

    @Test
    void makesASixDigitCodeOnceAndShowsTheSameOneAgain() {
        HandoverCode first = handoverCodes.showForOwner(asha.getId(), pickup.getId());
        assertThat(first.code()).matches("[0-9]{6}");
        assertThat(first.state()).isEqualTo(State.ACTIVE);
        assertThat(first.issuedAt()).isEqualTo(clock.instant());
        assertThat(first.toString()).doesNotContain(first.code());

        clock.advance(Duration.ofMinutes(5));
        HandoverCode again = handoverCodes.showForOwner(asha.getId(), pickup.getId());
        assertThat(again.code()).isEqualTo(first.code());
        assertThat(again.issuedAt()).isEqualTo(first.issuedAt());
        assertThat(
                        jdbc.sql(
                                        "select count(*) from audit_events where type ="
                                                + " 'HANDOVER_CODE_ISSUED'")
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void theDatabaseNeverHoldsTheCodeInPlainText() {
        String code = handoverCodes.showForOwner(asha.getId(), pickup.getId()).code();

        // Only these columns exist: hashes, ciphertext and counters, nothing that is text.
        List<String> columns =
                jdbc.sql(
                                "select column_name || ':' || data_type from"
                                        + " information_schema.columns where table_name ="
                                        + " 'visit_handover_codes' order by ordinal_position")
                        .query(String.class)
                        .list();
        assertThat(columns)
                .containsExactly(
                        "visit_id:uuid",
                        "version:bigint",
                        "code_hash:bytea",
                        "code_nonce:bytea",
                        "code_ciphertext:bytea",
                        "issued_at:timestamp with time zone",
                        "verified_at:timestamp with time zone",
                        "failed_attempts:integer",
                        "locked_until:timestamp with time zone");
        Map<String, Object> row = row();
        assertThat((byte[]) row.get("code_hash")).hasSize(32);
        assertThat((byte[]) row.get("code_nonce")).hasSize(12);
        assertThat((byte[]) row.get("code_ciphertext")).hasSize(22);
        byte[] plain = code.getBytes(StandardCharsets.US_ASCII);
        for (String column : List.of("code_hash", "code_nonce", "code_ciphertext")) {
            assertThat(HexFormat.of().formatHex((byte[]) row.get(column)))
                    .as(column)
                    .doesNotContain(HexFormat.of().formatHex(plain));
        }
        // Not in any text form of the row, nor in the audit log.
        assertThat(
                        jdbc.sql(
                                        "select row_to_json(h)::text from visit_handover_codes h"
                                                + " where visit_id = ?")
                                .param(pickup.getId())
                                .query(String.class)
                                .single())
                .doesNotContain(code);
        assertThat(
                        jdbc.sql("select string_agg(detail::text, ' ') from audit_events")
                                .query(String.class)
                                .single())
                .doesNotContain(code);
    }

    @Test
    void onlyTheOwnerOfAPaidBookingGetsACode() {
        assertThatThrownBy(() -> handoverCodes.showForOwner(ravi.getId(), pickup.getId()))
                .isInstanceOfSatisfying(
                        HandoverCodes.UnavailableException.class,
                        refused -> assertThat(refused.isFound()).isFalse());
        assertThatThrownBy(() -> handoverCodes.rotateForOwner(ravi.getId(), pickup.getId()))
                .isInstanceOf(HandoverCodes.UnavailableException.class);

        Booking unpaid = bookings.save(BookingRows.awaitingPayment(asha, clock.instant()));
        Visit unpaidVisit =
                visits.save(
                        Visit.atAddress(
                                unpaid.getId(),
                                VisitKind.PICKUP,
                                LocalDate.of(2027, 1, 5),
                                "morning",
                                AddressKind.HOSTEL,
                                "lpu",
                                AddressLines.hostel("BH-4", "512", null),
                                clock.instant()));
        assertThatThrownBy(() -> handoverCodes.showForOwner(asha.getId(), unpaidVisit.getId()))
                .isInstanceOfSatisfying(
                        HandoverCodes.UnavailableException.class,
                        refused -> assertThat(refused.isFound()).isTrue());
        assertThat(
                        jdbc.sql("select count(*) from visit_handover_codes")
                                .query(Integer.class)
                                .single())
                .isZero();
    }

    @Test
    void theRightCodeIsAcceptedOnce() {
        String code = handoverCodes.showForOwner(asha.getId(), pickup.getId()).code();
        clock.advance(Duration.ofMinutes(1));
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), code)).isEqualTo(Check.VERIFIED);
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), code))
                .isEqualTo(Check.ALREADY_USED);
        assertThat(handoverCodes.showForOwner(asha.getId(), pickup.getId()).state())
                .isEqualTo(State.USED);
        assertThatThrownBy(() -> handoverCodes.rotateForOwner(asha.getId(), pickup.getId()))
                .isInstanceOf(HandoverCodes.UnavailableException.class);
        assertThat(row().get("verified_at")).isNotNull();
    }

    @Test
    void wrongTriesLockTheCodeThenEndIt() {
        String code = handoverCodes.showForOwner(asha.getId(), pickup.getId()).code();
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 1; i <= 4; i++) {
            assertThat(handoverCodes.verifyForStaff(pickup.getId(), wrong)).isEqualTo(Check.WRONG);
        }
        // The fifth wrong try locks it for 15 minutes, even for the right code.
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), "12345")).isEqualTo(Check.WRONG);
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), code)).isEqualTo(Check.LOCKED);
        HandoverCode locked = handoverCodes.showForOwner(asha.getId(), pickup.getId());
        assertThat(locked.state()).isEqualTo(State.LOCKED);
        assertThat(locked.lockedUntil()).isEqualTo(clock.instant().plus(Duration.ofMinutes(15)));
        assertThat(row().get("failed_attempts")).isEqualTo(5);

        clock.advance(Duration.ofMinutes(15));
        for (int i = 6; i <= 10; i++) {
            assertThat(handoverCodes.verifyForStaff(pickup.getId(), wrong)).isEqualTo(Check.WRONG);
        }
        // Ten: no more tries, not even the right code, until the student asks for a new one.
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), code)).isEqualTo(Check.BLOCKED);
        assertThat(handoverCodes.showForOwner(asha.getId(), pickup.getId()).state())
                .isEqualTo(State.BLOCKED);
        assertThat(row().get("failed_attempts")).isEqualTo(10);

        HandoverCode fresh = handoverCodes.rotateForOwner(asha.getId(), pickup.getId());
        assertThat(fresh.state()).isEqualTo(State.ACTIVE);
        assertThat(row().get("failed_attempts")).isEqualTo(0);
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), fresh.code()))
                .isEqualTo(Check.VERIFIED);
        assertThat(
                        jdbc.sql(
                                        "select count(*) from audit_events where type ="
                                                + " 'HANDOVER_CODE_FAILED'")
                                .query(Integer.class)
                                .single())
                .isEqualTo(10);
    }

    @Test
    void aNewCodeReplacesTheOldOne() {
        String old = handoverCodes.showForOwner(asha.getId(), pickup.getId()).code();
        HandoverCode fresh = handoverCodes.rotateForOwner(asha.getId(), pickup.getId());
        // Nearly always another code; either way, the row got a new nonce.
        assertThat(handoverCodes.showForOwner(asha.getId(), pickup.getId()).code())
                .isEqualTo(fresh.code());
        if (!old.equals(fresh.code())) {
            assertThat(handoverCodes.verifyForStaff(pickup.getId(), old)).isEqualTo(Check.WRONG);
        }
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), fresh.code()))
                .isEqualTo(Check.VERIFIED);
    }

    @Test
    void parallelWrongTriesAreAllCounted() throws Exception {
        String code = handoverCodes.showForOwner(asha.getId(), pickup.getId()).code();
        String wrong = code.equals("000000") ? "111111" : "000000";
        int tries = 12;
        ExecutorService pool = Executors.newFixedThreadPool(tries);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Check>> results = new ArrayList<>();
        for (int i = 0; i < tries; i++) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return handoverCodes.verifyForStaff(pickup.getId(), wrong);
                            }));
        }
        start.countDown();
        List<Check> checks = new ArrayList<>();
        for (Future<Check> result : results) {
            checks.add(result.get());
        }
        pool.shutdown();
        // Exactly five were counted; the others found the code locked.
        assertThat(checks).filteredOn(Check.WRONG::equals).hasSize(5);
        assertThat(checks).filteredOn(Check.LOCKED::equals).hasSize(tries - 5);
        assertThat(row().get("failed_attempts")).isEqualTo(5);
    }

    @Test
    void aCiphertextMovedToAnotherVisitDoesNotOpen() {
        Visit other = paidVisit(asha);
        String code = handoverCodes.showForOwner(asha.getId(), pickup.getId()).code();
        handoverCodes.showForOwner(asha.getId(), other.getId());
        // Copy the encrypted code of the first visit onto the second one.
        jdbc.sql(
                        "update visit_handover_codes o set code_hash = p.code_hash, code_nonce ="
                                + " p.code_nonce, code_ciphertext = p.code_ciphertext from"
                                + " visit_handover_codes p where p.visit_id = ? and o.visit_id = ?")
                .params(pickup.getId(), other.getId())
                .update();
        // The key and the associated data are the visit's own: it does not open, the copied hash
        // does not match, and a new code is made.
        assertThat(handoverCodes.verifyForStaff(other.getId(), code)).isEqualTo(Check.WRONG);
        HandoverCode shown = handoverCodes.showForOwner(asha.getId(), other.getId());
        assertThat(shown.state()).isEqualTo(State.ACTIVE);
        assertThat(handoverCodes.verifyForStaff(other.getId(), shown.code()))
                .isEqualTo(Check.VERIFIED);
    }

    @Test
    void aVisitWithoutACodeIsSaidSo() {
        assertThat(handoverCodes.verifyForStaff(pickup.getId(), "123456")).isEqualTo(Check.NO_CODE);
    }

    @Test
    void refusesRowsThatBreakTheRules() {
        handoverCodes.showForOwner(asha.getId(), pickup.getId());
        for (String set :
                List.of(
                        "code_hash = '\\x00'::bytea",
                        "code_nonce = '\\x00'::bytea",
                        "code_ciphertext = '\\x00'::bytea",
                        "failed_attempts = 11",
                        "failed_attempts = -1",
                        "verified_at = issued_at - interval '1 second'",
                        "verified_at = issued_at, locked_until = issued_at + interval '1 minute'")) {
            assertThatThrownBy(() -> jdbc.sql("update visit_handover_codes set " + set).update())
                    .as(set)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }
}
