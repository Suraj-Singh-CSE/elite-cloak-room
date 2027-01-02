package com.elitecloakroom.api.address;

/**
 * The three buttons of the address popup (D15). The database has the same list in {@code
 * addresses_kind_check} and {@code visits_address_kind_check}.
 */
public enum AddressKind {
    /** A hostel on a campus: hostel or block and room. */
    HOSTEL,
    /** House or flat, street, city, state and PIN code. */
    HOME,
    /** The same fields as {@link #HOME}. */
    OTHER
}
