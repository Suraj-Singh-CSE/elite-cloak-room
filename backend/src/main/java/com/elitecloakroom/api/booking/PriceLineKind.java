package com.elitecloakroom.api.booking;

/**
 * What a line of the price breakdown (C5, D16) is for. The database has the same list in {@code
 * booking_price_lines_kind_check}, and refuses a discount that does not take money off or another
 * line that does.
 */
public enum PriceLineKind {
    PLAN,
    ADD_ON,
    PACKING,
    EXTRA_WEEKS,
    /** Free pick-up and drop-off, a line of 0 on the invoice. A fee has a kind of its own. */
    VISITS,
    SHORT_NOTICE_FEE,
    SAME_DAY_FEE,
    DISCOUNT_EARLY_BIRD,
    DISCOUNT_REFERRAL;

    /** Discounts are the only negative lines. */
    public boolean isDiscount() {
        return this == DISCOUNT_EARLY_BIRD || this == DISCOUNT_REFERRAL;
    }
}
