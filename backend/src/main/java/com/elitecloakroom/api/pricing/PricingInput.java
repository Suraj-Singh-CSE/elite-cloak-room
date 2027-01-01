package com.elitecloakroom.api.pricing;

import com.elitecloakroom.api.booking.BookingPlan;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What the student chose. Only choices, never an amount: every price comes from settings.json.
 *
 * @param plan only {@link BookingPlan#BASIC} in Phase 3
 * @param locationId an id of {@code locations} in settings.json
 * @param addOns item id to quantity, on top of what the plan includes; empty for none
 * @param packing the packing service (only while features.packing is on)
 * @param extraWeeks extra weeks of storage, 0 to storage.maxExtraWeeks
 * @param pickupDate the pick-up date in business.timeZone
 * @param referral whether a referral code was given and accepted (only while features.referral is
 *     on; Phase 3 has no referral input and always passes false)
 */
public record PricingInput(
        BookingPlan plan,
        String locationId,
        Map<String, Integer> addOns,
        boolean packing,
        int extraWeeks,
        LocalDate pickupDate,
        boolean referral) {

    public PricingInput {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(locationId, "locationId");
        Objects.requireNonNull(addOns, "addOns");
        Objects.requireNonNull(pickupDate, "pickupDate");
        Map<String, Integer> copy = new LinkedHashMap<>();
        addOns.forEach(
                (item, quantity) ->
                        copy.put(
                                Objects.requireNonNull(item, "add-on id"),
                                Objects.requireNonNull(quantity, "add-on quantity")));
        addOns = Collections.unmodifiableMap(copy);
    }

    /** A Basic booking at this location with no add-ons, packing, extra weeks or referral. */
    public static PricingInput basic(String locationId, LocalDate pickupDate) {
        return new PricingInput(
                BookingPlan.BASIC, locationId, Map.of(), false, 0, pickupDate, false);
    }
}
