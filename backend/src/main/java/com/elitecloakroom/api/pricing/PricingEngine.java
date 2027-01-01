package com.elitecloakroom.api.pricing;

import com.elitecloakroom.api.booking.BookingItem;
import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.BookingPlan;
import com.elitecloakroom.api.booking.PriceLineKind;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.Item;
import com.elitecloakroom.api.settings.BusinessSettings.ItemSize;
import com.elitecloakroom.api.settings.BusinessSettings.Location;
import com.elitecloakroom.api.settings.BusinessSettings.LocationStatus;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Works out the price of a booking from the student's choices and settings.json. The only place
 * where the API calculates money: the browser sends choices, never amounts.
 *
 * <p>Pure and deterministic: no database, no clock. The caller passes {@code today}, the date in
 * business.timeZone. All amounts are whole paise in {@code long}, added and multiplied with {@link
 * Math#addExact} and {@link Math#multiplyExact}, so an impossible amount fails loudly instead of
 * wrapping around. The rules are in backend/README.md ("Pricing (part 3.1)").
 *
 * <p>The lines come in this order: plan, add-ons (in the order of {@code items} in settings.json),
 * packing, pick-up (free, or the fee), extra weeks, early-bird discount, referral discount.
 */
public final class PricingEngine {

    /** The highest quantity of one add-on, the same as {@code booking_items_quantity_check}. */
    public static final int MAX_ADD_ON_QUANTITY = BookingItem.MAX_QUANTITY;

    /** The highest quantity of a price line, from {@code booking_price_lines_quantity_check}. */
    static final int MAX_LINE_QUANTITY = 100;

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    private final BusinessSettings settings;
    private final String settingsVersion;
    private final Map<String, Item> itemsById = new HashMap<>();
    private final Map<String, Location> locationsById = new HashMap<>();

    /**
     * @param settingsVersion SHA-256 in lower-case hex of the settings, see {@link SettingsVersion}
     * @throws IllegalArgumentException if the settings could produce a price the database refuses
     */
    public PricingEngine(BusinessSettings settings, String settingsVersion) {
        this.settings = Objects.requireNonNull(settings, "settings");
        if (settingsVersion == null || !SHA256_HEX.matcher(settingsVersion).matches()) {
            throw new IllegalArgumentException("settingsVersion must be a SHA-256 in hex");
        }
        this.settingsVersion = settingsVersion;
        settings.items().forEach(item -> itemsById.put(item.id(), item));
        settings.locations().forEach(location -> locationsById.put(location.id(), location));
        if (settings.storage().maxExtraWeeks() > MAX_LINE_QUANTITY) {
            throw new IllegalArgumentException(
                    "storage.maxExtraWeeks must be at most " + MAX_LINE_QUANTITY);
        }
        for (var included : settings.plans().basic().includes()) {
            if (!itemsById.containsKey(included.item())
                    || included.quantity() > MAX_ADD_ON_QUANTITY) {
                throw new IllegalArgumentException("plans.basic.includes has an impossible item");
            }
        }
    }

    public String settingsVersion() {
        return settingsVersion;
    }

    /**
     * @param today the date in business.timeZone when the price is worked out
     * @throws PricingException if a choice is not allowed
     * @throws ArithmeticException if the settings hold amounts too large for a {@code long}
     */
    public Quote quote(PricingInput input, LocalDate today) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(today, "today");
        var features = settings.features();

        if (input.plan() != BookingPlan.BASIC) {
            throw new PricingException(PricingFailure.PLAN_NOT_AVAILABLE);
        }
        checkLocation(input.locationId());
        Map<Item, Integer> addOns = checkedAddOns(input.addOns());
        if (input.packing() && !features.packing()) {
            throw new PricingException(PricingFailure.PACKING_NOT_AVAILABLE);
        }
        if (input.extraWeeks() < 0 || input.extraWeeks() > settings.storage().maxExtraWeeks()) {
            throw new PricingException(PricingFailure.EXTRA_WEEKS_OUT_OF_RANGE);
        }
        if (input.referral() && !features.referral()) {
            throw new PricingException(PricingFailure.REFERRAL_NOT_AVAILABLE);
        }
        Quote.Line pickUp = pickUpLine(input.pickupDate(), today);

        List<Quote.Line> lines = new ArrayList<>();
        var basic = settings.plans().basic();
        int includedDays = settings.storage().includedDays();
        lines.add(
                new Quote.Line(
                        PriceLineKind.PLAN,
                        basic.name() + " Plan · " + includedDays + " days",
                        1,
                        basic.pricePaise()));
        addOns.forEach(
                (item, quantity) ->
                        lines.add(
                                new Quote.Line(
                                        PriceLineKind.ADD_ON,
                                        item.name() + " × " + quantity,
                                        quantity,
                                        itemPrice(item))));
        if (input.packing()) {
            lines.add(
                    new Quote.Line(
                            PriceLineKind.PACKING,
                            "Packing service",
                            1,
                            settings.packing().pricePaise()));
        }
        lines.add(pickUp);
        if (input.extraWeeks() > 0) {
            int weeks = input.extraWeeks();
            lines.add(
                    new Quote.Line(
                            PriceLineKind.EXTRA_WEEKS,
                            "Extra storage · " + weeks + (weeks == 1 ? " week" : " weeks"),
                            weeks,
                            settings.storage().extraWeekPaise()));
        }

        long subtotal = 0;
        long earlyBirdBase = 0;
        for (Quote.Line line : lines) {
            subtotal = Math.addExact(subtotal, line.amountPaise());
            if (countsForEarlyBird(line.kind())) {
                earlyBirdBase = Math.addExact(earlyBirdBase, line.amountPaise());
            }
        }

        long discount = 0;
        var earlyBird = settings.discounts().earlyBird();
        if (features.earlyBird()
                && !input.pickupDate().isBefore(today.plusDays(earlyBird.fromDaysAhead()))) {
            long amount = earlyBirdDiscount(earlyBirdBase, earlyBird.percent());
            if (amount > 0) {
                lines.add(
                        new Quote.Line(
                                PriceLineKind.DISCOUNT_EARLY_BIRD,
                                "Early-bird discount · " + earlyBird.percent() + "%",
                                1,
                                -amount));
                discount = Math.addExact(discount, amount);
            }
        }
        if (input.referral()) {
            long amount =
                    Math.min(
                            settings.discounts().referral().friendDiscountPaise(),
                            subtotal - discount);
            if (amount > 0) {
                lines.add(
                        new Quote.Line(
                                PriceLineKind.DISCOUNT_REFERRAL, "Referral discount", 1, -amount));
                discount = Math.addExact(discount, amount);
            }
        }

        return new Quote(
                lines,
                items(addOns),
                subtotal,
                discount,
                Math.subtractExact(subtotal, discount),
                includedDays,
                settingsVersion);
    }

    /**
     * What a booking of this plan stores with these add-ons, checked with the same rules as {@link
     * #quote}, without a date and without working out a total: the items of the plan (price 0) and
     * the add-ons in the order of settings.json, each with the price of one now. The booking API
     * stores them while the student fills in a draft; {@link #quote} replaces them when the booking
     * is priced.
     *
     * @throws PricingException {@code PLAN_NOT_AVAILABLE}, {@code UNKNOWN_ITEM}, {@code
     *     NOT_AN_ADD_ON} or {@code QUANTITY_OUT_OF_RANGE}
     */
    public List<Quote.Item> itemsFor(BookingPlan plan, Map<String, Integer> addOns) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(addOns, "addOns");
        if (plan != BookingPlan.BASIC) {
            throw new PricingException(PricingFailure.PLAN_NOT_AVAILABLE);
        }
        return items(checkedAddOns(addOns));
    }

    /**
     * The early-bird percentage of the base, rounded to whole paise, half up: an amount that ends
     * in exactly half a paisa gives the student the larger discount. {@code percent} is 0 to 100,
     * so the discount is never above the base.
     */
    static long earlyBirdDiscount(long basePaise, int percent) {
        return Math.addExact(Math.multiplyExact(basePaise, (long) percent), 50) / 100;
    }

    /**
     * The early-bird discount is a share of what the student buys: the plan, the add-ons, packing
     * and extra weeks. Pick-up fees never count (they cannot meet an early date anyway), nor do
     * other discounts.
     */
    private static boolean countsForEarlyBird(PriceLineKind kind) {
        return switch (kind) {
            case PLAN, ADD_ON, PACKING, EXTRA_WEEKS -> true;
            case VISITS, SHORT_NOTICE_FEE, SAME_DAY_FEE, DISCOUNT_EARLY_BIRD, DISCOUNT_REFERRAL ->
                    false;
        };
    }

    private void checkLocation(String locationId) {
        Location location = locationsById.get(locationId);
        if (location == null) {
            throw new PricingException(PricingFailure.UNKNOWN_LOCATION);
        }
        if (location.status() != LocationStatus.LIVE) {
            throw new PricingException(PricingFailure.LOCATION_NOT_LIVE);
        }
    }

    /** The add-ons in the order of settings.json, each checked. */
    private Map<Item, Integer> checkedAddOns(Map<String, Integer> requested) {
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            Item item = itemsById.get(entry.getKey());
            if (item == null) {
                throw new PricingException(PricingFailure.UNKNOWN_ITEM);
            }
            if (!item.canBeAddOn()) {
                throw new PricingException(PricingFailure.NOT_AN_ADD_ON);
            }
            int quantity = entry.getValue();
            if (quantity < 1 || quantity > MAX_ADD_ON_QUANTITY) {
                throw new PricingException(PricingFailure.QUANTITY_OUT_OF_RANGE);
            }
        }
        Map<Item, Integer> ordered = new LinkedHashMap<>();
        for (Item item : settings.items()) {
            Integer quantity = requested.get(item.id());
            if (quantity != null) {
                ordered.put(item, quantity);
            }
        }
        return ordered;
    }

    /**
     * Free from visits.freeFromDaysAhead days ahead. Today costs the same-day fee while
     * features.sameDay is on; the days between cost the short-notice fee while it is set. Any other
     * date before the free ones is not allowed, and a date in the past never is.
     */
    private Quote.Line pickUpLine(LocalDate pickupDate, LocalDate today) {
        long daysAhead = ChronoUnit.DAYS.between(today, pickupDate);
        var visits = settings.visits();
        if (daysAhead < 0) {
            throw new PricingException(PricingFailure.PICKUP_DATE_IN_PAST);
        }
        if (daysAhead >= visits.freeFromDaysAhead()) {
            return new Quote.Line(PriceLineKind.VISITS, "Pick-up & drop-off · Free", 1, 0);
        }
        if (daysAhead == 0) {
            if (settings.features().sameDay()) {
                return new Quote.Line(
                        PriceLineKind.SAME_DAY_FEE, "Same-day pick-up", 1, visits.sameDayPaise());
            }
            throw new PricingException(PricingFailure.PICKUP_DATE_TOO_SOON);
        }
        if (visits.shortNoticePaise() != null) {
            return new Quote.Line(
                    PriceLineKind.SHORT_NOTICE_FEE,
                    "Short-notice pick-up",
                    1,
                    visits.shortNoticePaise());
        }
        throw new PricingException(PricingFailure.PICKUP_DATE_TOO_SOON);
    }

    private long itemPrice(Item item) {
        return item.size() == ItemSize.BULKY
                ? settings.itemPrices().bulkyPaise()
                : settings.itemPrices().standardPaise();
    }

    private List<Quote.Item> items(Map<Item, Integer> addOns) {
        List<Quote.Item> items = new ArrayList<>();
        for (var included : settings.plans().basic().includes()) {
            items.add(
                    new Quote.Item(
                            included.item(),
                            BookingItemSource.PLAN_INCLUDED,
                            included.quantity(),
                            0));
        }
        addOns.forEach(
                (item, quantity) ->
                        items.add(
                                new Quote.Item(
                                        item.id(),
                                        BookingItemSource.ADD_ON,
                                        quantity,
                                        itemPrice(item))));
        return items;
    }
}
