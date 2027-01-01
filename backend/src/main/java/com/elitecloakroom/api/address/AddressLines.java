package com.elitecloakroom.api.address;

import jakarta.persistence.Embeddable;
import java.util.Objects;

/**
 * The text of an address, without its kind and location. Used by {@link Address} and, as a copy
 * made at booking time, by {@code booking.Visit}, so both follow the same rules.
 *
 * <p>The database refuses untrimmed or empty texts, control characters, texts that are too long and
 * a PIN code that is not 6 digits; a hostel needs the hostel and the room, a home or other address
 * needs house, street, city, state and PIN code. Validate input before it gets here, so that the
 * student gets a clear answer.
 */
@Embeddable
public class AddressLines {

    private String hostel;
    private String room;
    private String house;
    private String street;
    private String landmark;
    private String city;
    private String state;
    private String pinCode;

    /** For Hibernate only. */
    protected AddressLines() {}

    private AddressLines(
            String hostel,
            String room,
            String house,
            String street,
            String landmark,
            String city,
            String state,
            String pinCode) {
        this.hostel = hostel;
        this.room = room;
        this.house = house;
        this.street = street;
        this.landmark = landmark;
        this.city = city;
        this.state = state;
        this.pinCode = pinCode;
    }

    /** An address of kind {@link AddressKind#HOSTEL}. The landmark may be {@code null}. */
    public static AddressLines hostel(String hostel, String room, String landmark) {
        return new AddressLines(
                Objects.requireNonNull(hostel, "hostel"),
                Objects.requireNonNull(room, "room"),
                null,
                null,
                landmark,
                null,
                null,
                null);
    }

    /**
     * An address of kind {@link AddressKind#HOME} or {@link AddressKind#OTHER}. The landmark may be
     * {@code null}.
     */
    public static AddressLines home(
            String house,
            String street,
            String landmark,
            String city,
            String state,
            String pinCode) {
        return new AddressLines(
                null,
                null,
                Objects.requireNonNull(house, "house"),
                Objects.requireNonNull(street, "street"),
                landmark,
                Objects.requireNonNull(city, "city"),
                Objects.requireNonNull(state, "state"),
                Objects.requireNonNull(pinCode, "pinCode"));
    }

    /** A copy, so that an entity never shares an embedded object with another one. */
    public AddressLines copy() {
        return new AddressLines(hostel, room, house, street, landmark, city, state, pinCode);
    }

    public String getHostel() {
        return hostel;
    }

    public String getRoom() {
        return room;
    }

    public String getHouse() {
        return house;
    }

    public String getStreet() {
        return street;
    }

    public String getLandmark() {
        return landmark;
    }

    public String getCity() {
        return city;
    }

    public String getState() {
        return state;
    }

    public String getPinCode() {
        return pinCode;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AddressLines that
                && Objects.equals(hostel, that.hostel)
                && Objects.equals(room, that.room)
                && Objects.equals(house, that.house)
                && Objects.equals(street, that.street)
                && Objects.equals(landmark, that.landmark)
                && Objects.equals(city, that.city)
                && Objects.equals(state, that.state)
                && Objects.equals(pinCode, that.pinCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(hostel, room, house, street, landmark, city, state, pinCode);
    }

    /** Never the text: an address is personal data. */
    @Override
    public String toString() {
        return "AddressLines[hidden]";
    }
}
