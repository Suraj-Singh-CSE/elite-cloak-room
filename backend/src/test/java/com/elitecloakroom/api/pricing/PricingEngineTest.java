package com.elitecloakroom.api.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.tuple;

import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.BookingPlan;
import com.elitecloakroom.api.booking.PriceLineKind;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.TestSettings;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The rules of {@link PricingEngine}. Amounts are those of settings.json; tests that need another
 * value change it with an override, the same way the shared vectors do.
 */
class PricingEngineTest {

    private static final String VERSION = "0123456789abcdef".repeat(4);
    private static final LocalDate TODAY = LocalDate.parse("2027-05-10");

    /** Free and without early bird with today's settings (5 days ahead). */
    private static final LocalDate FREE_DAY = TODAY.plusDays(5);

    private static final BusinessSettings SETTINGS = TestSettings.current();
    private static final PricingEngine ENGINE = new PricingEngine(SETTINGS, VERSION);

    private static PricingEngine engine(Map<String, ?> override) {
        return new PricingEngine(TestSettings.with(override), VERSION);
    }

    private static PricingInput input(
            Map<String, Integer> addOns, boolean packing, int extraWeeks, LocalDate pickupDate) {
        return new PricingInput(
                BookingPlan.BASIC, "lpu", addOns, packing, extraWeeks, pickupDate, false);
    }

    private static PricingInput addOns(Map<String, Integer> addOns) {
        return input(addOns, false, 0, FREE_DAY);
    }

    private static void refused(PricingFailure failure, ThrowingCallable call) {
        assertThatExceptionOfType(PricingException.class)
                .isThrownBy(call)
                .extracting(PricingException::getFailure)
                .isEqualTo(failure);
    }

    // --- The Basic plan
    // ---------------------------------------------------------------------------

    @Test
    void aBasicBookingWithNothingExtraCosts559Rupees() {
        Quote quote = ENGINE.quote(PricingInput.basic("lpu", FREE_DAY), TODAY);

        assertThat(quote.totalPaise()).isEqualTo(55_900);
        assertThat(quote.subtotalPaise()).isEqualTo(55_900);
        assertThat(quote.discountPaise()).isZero();
        assertThat(quote.lines())
                .extracting(
                        Quote.Line::kind,
                        Quote.Line::label,
                        Quote.Line::quantity,
                        Quote.Line::unitPaise)
                .containsExactly(
                        tuple(PriceLineKind.PLAN, "Basic Plan · 60 days", 1, 55_900L),
                        tuple(PriceLineKind.VISITS, "Pick-up & drop-off · Free", 1, 0L));
        assertThat(quote.storageDays()).isEqualTo(60);
        assertThat(quote.settingsVersion()).isEqualTo(VERSION);
    }

    @Test
    void theItemsOfThePlanAreStoredAtNoPrice() {
        Quote quote = ENGINE.quote(addOns(Map.of("cycle", 1)), TODAY);

        assertThat(quote.items())
                .extracting(
                        Quote.Item::itemId,
                        Quote.Item::source,
                        Quote.Item::quantity,
                        Quote.Item::unitPricePaise)
                .containsExactly(
                        tuple("mattress", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("pillow", BookingItemSource.PLAN_INCLUDED, 2, 0L),
                        tuple("medium-box", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("trolley-bag", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("bucket", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("cycle", BookingItemSource.ADD_ON, 1, 29_900L));
    }

    @ParameterizedTest
    @EnumSource(
            value = BookingPlan.class,
            names = {"GROUP", "CUSTOM"})
    void refusesThePlansOfPhase3b(BookingPlan plan) {
        PricingInput input = new PricingInput(plan, "lpu", Map.of(), false, 0, FREE_DAY, false);
        refused(PricingFailure.PLAN_NOT_AVAILABLE, () -> ENGINE.quote(input, TODAY));
    }

    // --- Location
    // ---------------------------------------------------------------------------------

    @Test
    void refusesAnUnknownLocation() {
        refused(
                PricingFailure.UNKNOWN_LOCATION,
                () -> ENGINE.quote(PricingInput.basic("LPU", FREE_DAY), TODAY));
    }

    @Test
    void refusesALocationThatIsNotLive() {
        PricingEngine engine =
                engine(
                        Map.of(
                                "locations",
                                List.of(
                                        Map.of(
                                                "id", "lpu",
                                                "name", "LPU Campus",
                                                "city", "Phagwara",
                                                "state", "Punjab",
                                                "status", "coming-soon"))));
        refused(
                PricingFailure.LOCATION_NOT_LIVE,
                () -> engine.quote(PricingInput.basic("lpu", FREE_DAY), TODAY));
    }

    // --- Add-ons
    // ----------------------------------------------------------------------------------

    @Test
    void addOnsCostTheirSizeAndComeInTheOrderOfTheSettings() {
        Map<String, Integer> chosen = new LinkedHashMap<>();
        chosen.put("cycle", 2);
        chosen.put("medium-box", 3);
        Quote quote = ENGINE.quote(addOns(chosen), TODAY);

        assertThat(quote.lines())
                .filteredOn(line -> line.kind() == PriceLineKind.ADD_ON)
                .extracting(Quote.Line::label, Quote.Line::quantity, Quote.Line::unitPaise)
                .containsExactly(
                        tuple("Medium box × 3", 3, 14_900L), tuple("Cycle × 2", 2, 29_900L));
        assertThat(quote.totalPaise()).isEqualTo(55_900 + 3 * 14_900 + 2 * 29_900);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    void acceptsAddOnQuantitiesFrom1To20(int quantity) {
        assertThat(ENGINE.quote(addOns(Map.of("cooler", quantity)), TODAY).totalPaise())
                .isEqualTo(55_900 + quantity * 29_900L);
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 21, Integer.MAX_VALUE})
    void refusesOtherQuantities(int quantity) {
        refused(
                PricingFailure.QUANTITY_OUT_OF_RANGE,
                () -> ENGINE.quote(addOns(Map.of("cooler", quantity)), TODAY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"mattress", "pillow", "bucket"})
    void refusesItemsThatCannotBeAddedToAPlan(String item) {
        refused(PricingFailure.NOT_AN_ADD_ON, () -> ENGINE.quote(addOns(Map.of(item, 1)), TODAY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"piano", "Cycle", "", "cycle "})
    void refusesUnknownItems(String item) {
        refused(PricingFailure.UNKNOWN_ITEM, () -> ENGINE.quote(addOns(Map.of(item, 1)), TODAY));
    }

    // --- Packing and extra weeks ----------------------------------------------------------------

    @Test
    void packingIsRefusedWhileSwitchedOffAndChargedWhileOn() {
        refused(
                PricingFailure.PACKING_NOT_AVAILABLE,
                () -> ENGINE.quote(input(Map.of(), true, 0, FREE_DAY), TODAY));

        Quote quote =
                engine(Map.of("features", Map.of("packing", true)))
                        .quote(input(Map.of(), true, 0, FREE_DAY), TODAY);
        assertThat(quote.lines())
                .extracting(Quote.Line::kind)
                .containsExactly(PriceLineKind.PLAN, PriceLineKind.PACKING, PriceLineKind.VISITS);
        assertThat(quote.totalPaise()).isEqualTo(55_900 + 19_900);
    }

    @Test
    void extraWeeksCostThePriceOfAWeekEach() {
        Quote none = ENGINE.quote(input(Map.of(), false, 0, FREE_DAY), TODAY);
        assertThat(none.lines())
                .extracting(Quote.Line::kind)
                .doesNotContain(PriceLineKind.EXTRA_WEEKS);

        Quote most = ENGINE.quote(input(Map.of(), false, 16, FREE_DAY), TODAY);
        assertThat(most.lines().getLast())
                .extracting(Quote.Line::label, Quote.Line::quantity, Quote.Line::amountPaise)
                .containsExactly("Extra storage · 16 weeks", 16, 16 * 14_900L);
        assertThat(most.storageDays()).isEqualTo(60);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 17, Integer.MAX_VALUE, Integer.MIN_VALUE})
    void refusesExtraWeeksOutsideTheLimit(int weeks) {
        refused(
                PricingFailure.EXTRA_WEEKS_OUT_OF_RANGE,
                () -> ENGINE.quote(input(Map.of(), false, weeks, FREE_DAY), TODAY));
    }

    // --- Pick-up date
    // -----------------------------------------------------------------------------

    @Test
    void aDateInThePastIsNeverAllowed() {
        PricingEngine everythingOn =
                engine(
                        Map.of(
                                "features", Map.of("sameDay", true),
                                "visits", Map.of("shortNoticePaise", 4_900)));
        for (LocalDate date : List.of(TODAY.minusDays(1), TODAY.minusYears(1))) {
            refused(
                    PricingFailure.PICKUP_DATE_IN_PAST,
                    () -> everythingOn.quote(PricingInput.basic("lpu", date), TODAY));
        }
    }

    @Test
    void todayCostsTheSameDayFeeOnlyWhileSameDayIsOn() {
        refused(
                PricingFailure.PICKUP_DATE_TOO_SOON,
                () -> ENGINE.quote(PricingInput.basic("lpu", TODAY), TODAY));

        Quote quote =
                engine(Map.of("features", Map.of("sameDay", true)))
                        .quote(PricingInput.basic("lpu", TODAY), TODAY);
        assertThat(quote.lines().getLast())
                .extracting(Quote.Line::kind, Quote.Line::label, Quote.Line::unitPaise)
                .containsExactly(PriceLineKind.SAME_DAY_FEE, "Same-day pick-up", 9_900L);
        assertThat(quote.lines()).extracting(Quote.Line::kind).doesNotContain(PriceLineKind.VISITS);
        assertThat(quote.totalPaise()).isEqualTo(55_900 + 9_900);
    }

    @Test
    void theShortNoticeFeeNeverStandsInForSameDay() {
        PricingEngine engine = engine(Map.of("visits", Map.of("shortNoticePaise", 4_900)));
        refused(
                PricingFailure.PICKUP_DATE_TOO_SOON,
                () -> engine.quote(PricingInput.basic("lpu", TODAY), TODAY));
    }

    @Test
    void theDaysBeforeTheFreeOnesNeedTheShortNoticePrice() {
        refused(
                PricingFailure.PICKUP_DATE_TOO_SOON,
                () -> ENGINE.quote(PricingInput.basic("lpu", TODAY.plusDays(1)), TODAY));

        PricingEngine engine =
                engine(Map.of("visits", Map.of("shortNoticePaise", 4_900, "freeFromDaysAhead", 3)));
        for (int days = 1; days <= 2; days++) {
            Quote quote = engine.quote(PricingInput.basic("lpu", TODAY.plusDays(days)), TODAY);
            assertThat(quote.lines().getLast())
                    .extracting(Quote.Line::kind, Quote.Line::label, Quote.Line::unitPaise)
                    .containsExactly(
                            PriceLineKind.SHORT_NOTICE_FEE, "Short-notice pick-up", 4_900L);
        }
        assertThat(engine.quote(PricingInput.basic("lpu", TODAY.plusDays(3)), TODAY).totalPaise())
                .isEqualTo(55_900);
    }

    @Test
    void pickUpIsFreeFromTheFirstFreeDay() {
        Quote quote = ENGINE.quote(PricingInput.basic("lpu", TODAY.plusDays(2)), TODAY);
        assertThat(quote.lines().getLast().kind()).isEqualTo(PriceLineKind.VISITS);
        assertThat(quote.lines().getLast().amountPaise()).isZero();
    }

    // --- Early bird
    // -------------------------------------------------------------------------------

    private static final Map<String, ?> EARLY_BIRD_ON =
            Map.of("features", Map.of("earlyBird", true));

    @Test
    void earlyBirdStartsExactlyFromDaysAheadAndOnlyWhileOn() {
        PricingEngine on = engine(EARLY_BIRD_ON);
        PricingInput fourteen = input(Map.of("cycle", 1), false, 0, TODAY.plusDays(14));
        PricingInput thirteen = input(Map.of("cycle", 1), false, 0, TODAY.plusDays(13));

        Quote quote = on.quote(fourteen, TODAY);
        assertThat(quote.lines().getLast())
                .extracting(Quote.Line::kind, Quote.Line::label, Quote.Line::unitPaise)
                .containsExactly(
                        PriceLineKind.DISCOUNT_EARLY_BIRD, "Early-bird discount · 10%", -8_580L);
        assertThat(quote.discountPaise()).isEqualTo(8_580);
        assertThat(quote.totalPaise()).isEqualTo(85_800 - 8_580);

        assertThat(on.quote(thirteen, TODAY).discountPaise()).isZero();
        assertThat(ENGINE.quote(fourteen, TODAY).discountPaise()).isZero();
    }

    @Test
    void earlyBirdCountsThePlanAddOnsPackingAndExtraWeeks() {
        PricingEngine on = engine(Map.of("features", Map.of("earlyBird", true, "packing", true)));
        Quote quote = on.quote(input(Map.of("cycle", 1), true, 2, TODAY.plusDays(30)), TODAY);
        long base = 55_900 + 29_900 + 19_900 + 2 * 14_900;
        assertThat(quote.subtotalPaise()).isEqualTo(base);
        assertThat(quote.discountPaise()).isEqualTo(base / 10);
    }

    @Test
    void earlyBirdNeverCountsAPickUpFee() {
        // Not possible with today's settings; a short notice and an early bird on the same day.
        PricingEngine engine =
                engine(
                        Map.of(
                                "features", Map.of("earlyBird", true),
                                "discounts", Map.of("earlyBird", Map.of("fromDaysAhead", 1)),
                                "visits", Map.of("shortNoticePaise", 4_900)));
        Quote quote = engine.quote(PricingInput.basic("lpu", TODAY.plusDays(1)), TODAY);
        assertThat(quote.subtotalPaise()).isEqualTo(55_900 + 4_900);
        assertThat(quote.discountPaise()).isEqualTo(5_590);
    }

    @Test
    void aZeroPercentEarlyBirdAddsNoLine() {
        PricingEngine engine =
                engine(
                        Map.of(
                                "features", Map.of("earlyBird", true),
                                "discounts", Map.of("earlyBird", Map.of("percent", 0))));
        Quote quote = engine.quote(PricingInput.basic("lpu", TODAY.plusDays(20)), TODAY);
        assertThat(quote.lines())
                .extracting(Quote.Line::kind)
                .doesNotContain(PriceLineKind.DISCOUNT_EARLY_BIRD);
    }

    /** Each line: base, percent, discount. Half a paisa goes to the student. */
    @ParameterizedTest
    @CsvSource({
        "85800, 10, 8580",
        "85805, 10, 8581",
        "85804, 10, 8580",
        "85806, 10, 8581",
        "1, 50, 1",
        "1, 49, 0",
        "3, 50, 2",
        "0, 10, 0",
        "12345, 0, 0",
        "12345, 100, 12345",
        "99999, 33, 33000",
        "99997, 33, 32999"
    })
    void roundsTheEarlyBirdDiscountHalfUp(long base, int percent, long discount) {
        assertThat(PricingEngine.earlyBirdDiscount(base, percent)).isEqualTo(discount);
    }

    // --- Referral
    // ---------------------------------------------------------------------------------

    @Test
    void aReferralIsRefusedWhileSwitchedOff() {
        PricingInput referred =
                new PricingInput(BookingPlan.BASIC, "lpu", Map.of(), false, 0, FREE_DAY, true);
        refused(PricingFailure.REFERRAL_NOT_AVAILABLE, () -> ENGINE.quote(referred, TODAY));
    }

    @Test
    void aReferralTakesItsAmountOffAfterTheEarlyBird() {
        PricingEngine engine =
                engine(Map.of("features", Map.of("referral", true, "earlyBird", true)));
        PricingInput referred =
                new PricingInput(
                        BookingPlan.BASIC, "lpu", Map.of(), false, 0, TODAY.plusDays(20), true);
        Quote quote = engine.quote(referred, TODAY);
        assertThat(quote.lines())
                .extracting(Quote.Line::kind, Quote.Line::amountPaise)
                .containsExactly(
                        tuple(PriceLineKind.PLAN, 55_900L),
                        tuple(PriceLineKind.VISITS, 0L),
                        tuple(PriceLineKind.DISCOUNT_EARLY_BIRD, -5_590L),
                        tuple(PriceLineKind.DISCOUNT_REFERRAL, -10_000L));
        assertThat(quote.totalPaise()).isEqualTo(55_900 - 5_590 - 10_000);
    }

    @Test
    void theDiscountIsNeverMoreThanTheSubtotal() {
        PricingEngine engine =
                engine(
                        Map.of(
                                "features", Map.of("referral", true, "earlyBird", true),
                                "discounts",
                                        Map.of(
                                                "earlyBird", Map.of("percent", 100),
                                                "referral",
                                                        Map.of("friendDiscountPaise", 1_000_000))));
        PricingInput referred =
                new PricingInput(
                        BookingPlan.BASIC, "lpu", Map.of(), false, 0, TODAY.plusDays(20), true);
        Quote quote = engine.quote(referred, TODAY);
        assertThat(quote.discountPaise()).isEqualTo(quote.subtotalPaise());
        assertThat(quote.totalPaise()).isZero();
        // The early bird took everything; a referral line of 0 would break the database check.
        assertThat(quote.lines())
                .extracting(Quote.Line::kind)
                .doesNotContain(PriceLineKind.DISCOUNT_REFERRAL);

        PricingEngine bigReferral =
                engine(
                        Map.of(
                                "features", Map.of("referral", true),
                                "discounts",
                                        Map.of(
                                                "referral",
                                                Map.of("friendDiscountPaise", 1_000_000))));
        Quote capped = bigReferral.quote(referred, TODAY);
        assertThat(capped.lines().getLast().amountPaise()).isEqualTo(-55_900);
        assertThat(capped.totalPaise()).isZero();
    }

    // --- Bounds and the shape of a quote ---------------------------------------------------------

    @Test
    void theLargestBookingCannotOverflow() {
        PricingEngine engine =
                engine(
                        Map.of(
                                "features",
                                Map.of("packing", true, "earlyBird", true, "referral", true)));
        Map<String, Integer> everything = new HashMap<>();
        SETTINGS.items().stream()
                .filter(BusinessSettings.Item::canBeAddOn)
                .forEach(item -> everything.put(item.id(), PricingEngine.MAX_ADD_ON_QUANTITY));
        PricingInput largest =
                new PricingInput(
                        BookingPlan.BASIC,
                        "lpu",
                        everything,
                        true,
                        SETTINGS.storage().maxExtraWeeks(),
                        TODAY.plusYears(5),
                        true);
        Quote quote = engine.quote(largest, TODAY);
        assertThat(quote.totalPaise())
                .isPositive()
                .isEqualTo(quote.lines().stream().mapToLong(Quote.Line::amountPaise).sum());
        // About ₹21,000 with today's prices: a long holds 10^18 rupees more than that.
        assertThat(quote.subtotalPaise()).isLessThan(100_000_000L);
    }

    @Test
    void absurdPricesFailInsteadOfWrappingAround() {
        PricingEngine engine =
                engine(Map.of("itemPrices", Map.of("bulkyPaise", Long.MAX_VALUE / 2)));
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> engine.quote(addOns(Map.of("cycle", 3)), TODAY));
    }

    @Test
    void refusesSettingsThatTheDatabaseWouldRefuse() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                new PricingEngine(
                                        TestSettings.with(
                                                Map.of("storage", Map.of("maxExtraWeeks", 101))),
                                        VERSION));
        assertThatIllegalArgumentException().isThrownBy(() -> new PricingEngine(SETTINGS, "abc"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PricingEngine(SETTINGS, VERSION.toUpperCase()));
    }

    @Test
    void theSameChoicesAlwaysGiveTheSamePrice() {
        Map<String, Integer> one = new LinkedHashMap<>();
        one.put("cycle", 1);
        one.put("cooler", 2);
        Map<String, Integer> other = new LinkedHashMap<>();
        other.put("cooler", 2);
        other.put("cycle", 1);
        assertThat(ENGINE.quote(addOns(one), TODAY)).isEqualTo(ENGINE.quote(addOns(other), TODAY));
    }

    @Test
    void theInputKeepsItsOwnCopyOfTheAddOns() {
        Map<String, Integer> chosen = new HashMap<>(Map.of("cycle", 1));
        PricingInput input = addOns(chosen);
        chosen.put("cooler", 1);
        assertThat(input.addOns()).containsOnlyKeys("cycle");
    }

    /**
     * Random valid choices with random switches: the total is always the sum of the lines and the
     * subtotal minus the discount, the discount is never above the subtotal, and every line fits
     * the checks of the database.
     */
    @Test
    void randomBookingsAlwaysAddUp() {
        Random random = new Random(20270101);
        List<String> addOnIds =
                SETTINGS.items().stream()
                        .filter(BusinessSettings.Item::canBeAddOn)
                        .map(BusinessSettings.Item::id)
                        .toList();
        for (int round = 0; round < 300; round++) {
            boolean packing = random.nextBoolean();
            boolean sameDay = random.nextBoolean();
            boolean earlyBird = random.nextBoolean();
            boolean referral = random.nextBoolean();
            Map<String, Object> visits = new HashMap<>();
            visits.put("shortNoticePaise", random.nextBoolean() ? null : random.nextInt(20_000));
            PricingEngine engine =
                    engine(
                            Map.of(
                                    "features",
                                            Map.of(
                                                    "packing", packing,
                                                    "sameDay", sameDay,
                                                    "earlyBird", earlyBird,
                                                    "referral", referral),
                                    "visits", visits,
                                    "discounts",
                                            Map.of(
                                                    "earlyBird",
                                                    Map.of(
                                                            "percent",
                                                            random.nextInt(101),
                                                            "fromDaysAhead",
                                                            1 + random.nextInt(30)),
                                                    "referral",
                                                    Map.of(
                                                            "friendDiscountPaise",
                                                            random.nextInt(200_000),
                                                            "referrerCreditPaise",
                                                            0)),
                                    "itemPrices",
                                            Map.of(
                                                    "standardPaise", random.nextInt(50_000),
                                                    "bulkyPaise", random.nextInt(50_000))));
            for (int booking = 0; booking < 20; booking++) {
                Map<String, Integer> chosen = new HashMap<>();
                for (String id : addOnIds) {
                    if (random.nextInt(3) == 0) {
                        chosen.put(id, 1 + random.nextInt(PricingEngine.MAX_ADD_ON_QUANTITY));
                    }
                }
                PricingInput input =
                        new PricingInput(
                                BookingPlan.BASIC,
                                "lpu",
                                chosen,
                                packing && random.nextBoolean(),
                                random.nextInt(SETTINGS.storage().maxExtraWeeks() + 1),
                                TODAY.plusDays(random.nextInt(60)),
                                referral && random.nextBoolean());
                Quote quote;
                try {
                    quote = engine.quote(input, TODAY);
                } catch (PricingException tooSoon) {
                    assertThat(tooSoon.getFailure()).isEqualTo(PricingFailure.PICKUP_DATE_TOO_SOON);
                    continue;
                }
                checkAddsUp(quote);
            }
        }
    }

    private static void checkAddsUp(Quote quote) {
        long sum = 0;
        long positive = 0;
        long negative = 0;
        for (Quote.Line line : quote.lines()) {
            sum += line.amountPaise();
            if (line.kind().isDiscount()) {
                assertThat(line.amountPaise()).isNegative();
                negative -= line.amountPaise();
            } else {
                assertThat(line.unitPaise()).isNotNegative();
                positive += line.amountPaise();
            }
            if (line.kind() == PriceLineKind.VISITS) {
                assertThat(line.amountPaise()).isZero();
            }
            assertThat(line.quantity()).isBetween(1, PricingEngine.MAX_LINE_QUANTITY);
            assertThat(line.label())
                    .isNotBlank()
                    .hasSizeLessThanOrEqualTo(120)
                    .isEqualTo(line.label().strip());
        }
        assertThat(quote.lines()).hasSizeLessThanOrEqualTo(50);
        assertThat(quote.totalPaise()).isEqualTo(sum);
        assertThat(quote.subtotalPaise()).isEqualTo(positive);
        assertThat(quote.discountPaise()).isEqualTo(negative).isLessThanOrEqualTo(positive);
        assertThat(quote.totalPaise()).isEqualTo(quote.subtotalPaise() - quote.discountPaise());
        assertThat(quote.totalPaise()).isNotNegative();
    }

    // --- Settings version
    // -------------------------------------------------------------------------

    @Test
    void theSettingsVersionIsTheSha256OfTheBytes() {
        assertThat(SettingsVersion.of("abc".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(SettingsVersion.of(TestSettings.fileBytes())).matches("[0-9a-f]{64}");
    }
}
