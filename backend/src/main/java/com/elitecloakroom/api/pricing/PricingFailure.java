package com.elitecloakroom.api.pricing;

/**
 * Why {@link PricingEngine} refused a choice. Each is a choice the booking flow must not offer, or
 * one a student sent by hand; part 3.3 turns them into error reasons of the API.
 */
public enum PricingFailure {
    /** Group or Custom plan: not built in Phase 3. */
    PLAN_NOT_AVAILABLE,
    /** The location is not in settings.json. */
    UNKNOWN_LOCATION,
    /** The location exists but is not live yet. */
    LOCATION_NOT_LIVE,
    /** An add-on that is not in settings.json. */
    UNKNOWN_ITEM,
    /** An item that cannot be added to a plan (canBeAddOn false), such as a second mattress. */
    NOT_AN_ADD_ON,
    /** An add-on quantity outside 1 to {@link PricingEngine#MAX_ADD_ON_QUANTITY}. */
    QUANTITY_OUT_OF_RANGE,
    /** Packing chosen while features.packing is off. */
    PACKING_NOT_AVAILABLE,
    /** Extra weeks outside 0 to storage.maxExtraWeeks. */
    EXTRA_WEEKS_OUT_OF_RANGE,
    /** A pick-up date before today. */
    PICKUP_DATE_IN_PAST,
    /** A pick-up date that is today or too close without a fee that allows it. */
    PICKUP_DATE_TOO_SOON,
    /** A referral code while features.referral is off. */
    REFERRAL_NOT_AVAILABLE
}
