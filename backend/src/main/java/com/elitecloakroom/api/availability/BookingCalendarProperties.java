package com.elitecloakroom.api.availability;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Rules of the booking calendar that the client has not been asked about yet, from {@code
 * app.booking} in application.yaml. They may move to packages/config/settings.json once the client
 * decides them (see docs/decisions.md); the prices and the notice switches are already there.
 *
 * @param pickupHorizonDays the last pick-up date is today + this many days (in Asia/Kolkata)
 * @param sameDayLeadTime a time slot can be booked only if it starts at least this long after now
 * @param closedDates dates without visits, such as holidays. Neither pick-ups nor returns
 * @param closedWeekdays weekdays without visits
 * @param fewLeftThreshold a slot with this many places left or fewer is shown as "Few left"
 * @param availabilityPerUserPerMinute calendar reads per user in any minute
 */
@Validated
@ConfigurationProperties("app.booking")
public record BookingCalendarProperties(
        @Min(1) @Max(365) int pickupHorizonDays,
        @NotNull @DurationMin(millis = 0) @DurationMax(hours = 48) Duration sameDayLeadTime,
        @NotNull List<@NotNull LocalDate> closedDates,
        @NotNull Set<@NotNull DayOfWeek> closedWeekdays,
        @Min(1) @Max(100) int fewLeftThreshold,
        @Min(1) @Max(1000) int availabilityPerUserPerMinute) {

    public BookingCalendarProperties {
        closedDates = closedDates == null ? List.of() : List.copyOf(closedDates);
        closedWeekdays = closedWeekdays == null ? Set.of() : Set.copyOf(closedWeekdays);
    }
}
