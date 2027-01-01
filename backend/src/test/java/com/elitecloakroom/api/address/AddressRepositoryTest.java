package com.elitecloakroom.api.address;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
class AddressRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00.123456Z");

    @Autowired private AddressRepository addresses;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    private UserAccount asha;
    private UserAccount ravi;

    @BeforeEach
    void createUsers() {
        TestDatabase.deleteAllRows(jdbc);
        asha = BookingRows.user(users, NOW);
        ravi = BookingRows.user(users, NOW);
    }

    static Address hostel(UserAccount owner) {
        return new Address(
                owner.getId(),
                AddressKind.HOSTEL,
                "lpu",
                AddressLines.hostel("BH-6 (Boys Hostel 6)", "218", "Near the mess entrance"),
                null,
                NOW);
    }

    static Address home(UserAccount owner) {
        return new Address(
                owner.getId(),
                AddressKind.HOME,
                "lpu",
                AddressLines.home(
                        "Flat 4B", "Model Town Road", null, "Phagwara", "Punjab", "144411"),
                "Home",
                NOW);
    }

    @Test
    void storesAnAddressAndFindsItOnlyForItsOwner() {
        Address saved = addresses.save(hostel(asha));

        Address found = addresses.findByIdAndUserId(saved.getId(), asha.getId()).orElseThrow();
        assertThat(found.getKind()).isEqualTo(AddressKind.HOSTEL);
        assertThat(found.getLocationId()).isEqualTo("lpu");
        assertThat(found.getLines().getHostel()).isEqualTo("BH-6 (Boys Hostel 6)");
        assertThat(found.getLines().getRoom()).isEqualTo("218");
        assertThat(found.getLines().getPinCode()).isNull();
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.isDefault()).isFalse();
        assertThat(found.getId().version()).isEqualTo(4);

        // Another student gets nothing, the same as for an ID that does not exist.
        assertThat(addresses.findByIdAndUserId(saved.getId(), ravi.getId())).isEmpty();
        assertThat(addresses.findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(ravi.getId()))
                .isEmpty();
        assertThat(addresses.findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(asha.getId()))
                .containsExactly(saved);
    }

    @Test
    void allowsOneDefaultAddressPerUser() {
        Address first = hostel(asha);
        first.makeDefault(NOW);
        addresses.save(first);
        Address other = home(ravi);
        other.makeDefault(NOW);
        addresses.save(other);

        Address second = home(asha);
        second.makeDefault(NOW);
        assertThatThrownBy(() -> addresses.save(second))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("addresses_one_default_per_user_key");

        // The refused entity is spent; the service makes a new one, as a new request would.
        assertThat(addresses.clearDefault(asha.getId(), NOW)).isEqualTo(1);
        Address replacement = home(asha);
        replacement.makeDefault(NOW);
        addresses.save(replacement);
        assertThat(addresses.findByUserIdAndIsDefaultTrue(asha.getId()))
                .get()
                .extracting(Address::getId)
                .isEqualTo(replacement.getId());
        assertThat(
                        addresses
                                .findByIdAndUserId(first.getId(), asha.getId())
                                .orElseThrow()
                                .isDefault())
                .isFalse();
        // The default of the other student is untouched.
        assertThat(addresses.findByUserIdAndIsDefaultTrue(ravi.getId())).isPresent();
    }

    @Test
    void archivesInsteadOfDeleting() {
        Address address = hostel(asha);
        address.makeDefault(NOW);
        addresses.save(address);

        Address stored = addresses.findByIdAndUserId(address.getId(), asha.getId()).orElseThrow();
        Instant later = NOW.plusSeconds(60);
        stored.archive(later);
        addresses.save(stored);

        Address archived = addresses.findByIdAndUserId(address.getId(), asha.getId()).orElseThrow();
        assertThat(archived.isArchived()).isTrue();
        assertThat(archived.isDefault()).isFalse();
        assertThat(archived.getArchivedAt()).isEqualTo(later);
        assertThat(addresses.findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(asha.getId()))
                .isEmpty();
        assertThatThrownBy(() -> archived.makeDefault(later))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update addresses set is_default = true where id = ?")
                                        .param(address.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("addresses_archived_default_check");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345", "1234567", "012345", "14441 1", "14441a", "", " 144411"})
    void refusesAPinCodeThatIsNotSixDigits(String pinCode) {
        addresses.save(home(asha));
        assertThatThrownBy(
                        () -> jdbc.sql("update addresses set pin_code = ?").param(pinCode).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("addresses_pin_code_check");
    }

    @Test
    void needsTheFieldsOfItsKind() {
        addresses.save(hostel(asha));
        addresses.save(home(ravi));
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update addresses set room = null where kind = 'HOSTEL'")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("addresses_fields_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update addresses set pin_code = null where kind = 'HOME'")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("addresses_fields_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update addresses set kind = 'OFFICE' where kind = 'HOME'")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("addresses_kind_check");
    }

    /** Each line: column, value, constraint. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    hostel      | ' BH-6'                  | addresses_hostel_check
                    room        | ''                       | addresses_room_check
                    landmark    | 'Near\tthe gate'         | addresses_landmark_check
                    landmark    | 'Line one\nline two'     | addresses_landmark_check
                    label       | 'A label that is far too long to be a short name' | addresses_label_check
                    location_id | 'LPU'                    | addresses_location_id_check
                    location_id | 'lpu campus'             | addresses_location_id_check
                    """)
    void refusesUntrimmedEmptyLongOrControlText(String column, String value, String constraint) {
        addresses.save(hostel(asha));
        String text = value.replace("\\t", "\t").replace("\\n", "\n");
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update addresses set " + column + " = ?")
                                        .param(text)
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void isDeletedWithItsUser() {
        addresses.save(hostel(asha));
        users.deleteById(asha.getId());
        assertThat(jdbc.sql("select count(*) from addresses").query(Long.class).single()).isZero();
    }

    @Test
    void showsOnlyIds() {
        Address address = home(asha);
        assertThat(address.toString()).doesNotContain("Flat", "144411", "Phagwara");
        assertThat(address.getLines().toString()).doesNotContain("Flat", "144411");
    }
}
