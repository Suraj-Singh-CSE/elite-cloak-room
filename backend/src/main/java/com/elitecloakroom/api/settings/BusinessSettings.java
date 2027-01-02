package com.elitecloakroom.api.settings;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Prices, rules, contact details and feature switches from packages/config/settings.json. The
 * schema next to that file explains each value.
 *
 * <p>Money is in paise. A type that can be null, such as {@code Long}, is used only for a value
 * that the client may not have confirmed yet. {@code BusinessSettingsSchemaTest} compares these
 * records with the schema.
 */
@JsonIgnoreProperties("$schema")
public record BusinessSettings(
        @NotNull @Valid Business business,
        @NotNull @Valid Contact contact,
        @NotNull @Valid Support support,
        @NotEmpty List<@NotNull @Valid Location> locations,
        @NotNull @Valid ItemPrices itemPrices,
        @NotEmpty List<@NotNull @Valid Item> items,
        @NotNull @Valid Plans plans,
        @NotNull @Valid Packing packing,
        @NotNull @Valid Storage storage,
        @NotNull @Valid Visits visits,
        @NotNull @Valid Discounts discounts,
        @NotNull @Valid Cancellation cancellation,
        @NotNull @Valid Tax tax,
        @NotNull @Valid DamageCover damageCover,
        @NotNull @Valid Features features,
        @NotNull List<@NotNull @Valid Unconfirmed> unconfirmed) {

    private static final String ID = "^[a-z][a-z0-9]*(-[a-z0-9]+)*$";
    private static final String PHONE_NUMBER = "^\\+91 [6-9]\\d{4} \\d{5}$";
    private static final String WEB_ADDRESS = "^https://[^\\s]+$";
    private static final String TIME = "HH:mm";

    public BusinessSettings {
        locations = immutable(locations);
        items = immutable(items);
        unconfirmed = immutable(unconfirmed);
    }

    /** The same settings with other feature switches, for the staging overrides (Deployment). */
    public BusinessSettings withFeatures(Features newFeatures) {
        return new BusinessSettings(
                business,
                contact,
                support,
                locations,
                itemPrices,
                items,
                plans,
                packing,
                storage,
                visits,
                discounts,
                cancellation,
                tax,
                damageCover,
                newFeatures,
                unconfirmed);
    }

    /** Unlike List.copyOf, lets null through, so that validation can say where it is. */
    private static <T> List<T> immutable(List<T> list) {
        return list == null ? null : Collections.unmodifiableList(new ArrayList<>(list));
    }

    public enum Currency {
        INR
    }

    /**
     * @param timeZone decides which day it is for a booking, whatever the time zone of the server
     */
    public record Business(
            @NotNull @Size(min = 1) String name,
            @NotNull Currency currency,
            @NotNull ZoneId timeZone) {

        static final String TIME_ZONE = "Asia/Kolkata";

        public Business {
            if (timeZone != null && !TIME_ZONE.equals(timeZone.getId())) {
                throw new IllegalArgumentException("must be " + TIME_ZONE);
            }
        }
    }

    public record Contact(
            @Pattern(regexp = PHONE_NUMBER) String phone,
            @Pattern(regexp = PHONE_NUMBER) String whatsapp,
            @NotNull @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") String email,
            @Size(min = 1) String address,
            @NotNull @Valid SocialProfiles socialProfiles) {}

    public record SocialProfiles(
            @Pattern(regexp = WEB_ADDRESS) String facebook,
            @Pattern(regexp = WEB_ADDRESS) String x,
            @Pattern(regexp = WEB_ADDRESS) String instagram) {}

    public record Support(
            @NotEmpty List<@NotNull @Valid Hours> hours, @Min(1) int replyWithinHours) {

        public Support {
            hours = immutable(hours);
        }
    }

    public record Hours(
            @NotNull @Pattern(regexp = ID) String id,
            @NotEmpty List<@NotNull Day> days,
            @NotNull @JsonFormat(pattern = TIME) LocalTime opens,
            @NotNull @JsonFormat(pattern = TIME) LocalTime closes) {

        public Hours {
            days = immutable(days);
        }
    }

    public enum Day {
        @JsonProperty("mon")
        MONDAY,
        @JsonProperty("tue")
        TUESDAY,
        @JsonProperty("wed")
        WEDNESDAY,
        @JsonProperty("thu")
        THURSDAY,
        @JsonProperty("fri")
        FRIDAY,
        @JsonProperty("sat")
        SATURDAY,
        @JsonProperty("sun")
        SUNDAY
    }

    public record Location(
            @NotNull @Pattern(regexp = ID) String id,
            @NotNull @Size(min = 1) String name,
            @NotNull @Size(min = 1) String city,
            @NotNull @Size(min = 1) String state,
            @NotNull LocationStatus status) {}

    public enum LocationStatus {
        @JsonProperty("live")
        LIVE,
        @JsonProperty("coming-soon")
        COMING_SOON
    }

    public record ItemPrices(@Min(0) long standardPaise, @Min(0) long bulkyPaise) {}

    public record Item(
            @NotNull @Pattern(regexp = ID) String id,
            @NotNull @Size(min = 1) String name,
            @NotNull ItemSize size,
            boolean canBeAddOn) {}

    public enum ItemSize {
        @JsonProperty("standard")
        STANDARD,
        @JsonProperty("bulky")
        BULKY
    }

    public record Plans(
            @NotNull @Valid BasicPlan basic,
            @NotNull @Valid GroupPlan group,
            @NotNull @Valid CustomPlan custom) {}

    public record BasicPlan(
            @NotNull @Size(min = 1) String name,
            @Min(0) long pricePaise,
            @NotEmpty List<@NotNull @Valid IncludedItem> includes) {

        public BasicPlan {
            includes = immutable(includes);
        }
    }

    public record IncludedItem(@NotNull @Pattern(regexp = ID) String item, @Min(1) int quantity) {}

    public record GroupPlan(
            @NotNull @Size(min = 1) String name,
            @Min(0) long pricePerPersonPaise,
            @Min(2) int minPeople,
            @Min(2) int maxPeople,
            @Min(1) int holdHours) {}

    public record CustomPlan(@NotNull @Size(min = 1) String name) {}

    public record Packing(@Min(0) long pricePaise) {}

    public record Storage(
            @Min(1) int includedDays,
            @Min(0) long extraWeekPaise,
            @Min(0) int maxExtraWeeks,
            @Min(1) int reminderDaysBeforeEnd) {}

    public record Visits(
            @NotEmpty List<@NotNull @Valid TimeSlot> timeSlots,
            @Min(1) int freeFromDaysAhead,
            @Min(0) Long shortNoticePaise,
            @Min(0) long sameDayPaise,
            @Min(0) int freeRescheduleHours,
            @Min(1) @Max(1000) int slotCapacity) {

        public Visits {
            timeSlots = immutable(timeSlots);
        }
    }

    public record TimeSlot(
            @NotNull @Pattern(regexp = ID) String id,
            @NotNull @JsonFormat(pattern = TIME) LocalTime start,
            @NotNull @JsonFormat(pattern = TIME) LocalTime end) {}

    public record Discounts(
            @NotNull @Valid EarlyBird earlyBird, @NotNull @Valid Referral referral) {}

    public record EarlyBird(@Min(0) @Max(100) int percent, @Min(1) int fromDaysAhead) {}

    public record Referral(@Min(0) long friendDiscountPaise, @Min(0) long referrerCreditPaise) {}

    public record Cancellation(
            @Min(0) Integer fullRefundDaysBefore,
            @Min(0) Long lateFeePaise,
            @Min(0) Long pickUpDayFeePaise,
            boolean planRefundableAfterPickUp,
            @NotNull @Valid WorkingDays refundWorkingDays) {}

    public record WorkingDays(@Min(0) int min, @Min(0) int max) {}

    public record Tax(boolean includedInPrices) {}

    public record DamageCover(@Min(0) Long maxPaise) {}

    public record Features(
            boolean groupBooking,
            boolean customPlan,
            boolean packing,
            boolean sameDay,
            boolean earlyBird,
            boolean referral,
            boolean onlinePayment,
            boolean googleLogin) {}

    public record Unconfirmed(
            @NotNull @Size(min = 1) String path, @NotNull @Size(min = 1) String question) {}
}
