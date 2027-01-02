package com.elitecloakroom.api.availability;

import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.Features;
import com.elitecloakroom.api.settings.BusinessSettings.Storage;
import com.elitecloakroom.api.settings.BusinessSettings.Visits;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/** settings.json of the build, with the values a calendar test changes. */
final class CalendarSettings {

    private CalendarSettings() {}

    static BusinessSettings real() {
        try (InputStream content = new ClassPathResource("settings.json").getInputStream()) {
            return JsonMapper.builder().build().readValue(content, BusinessSettings.class);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    static BookingCalendarProperties properties() {
        return new BookingCalendarProperties(90, Duration.ofHours(2), List.of(), Set.of(), 3, 120);
    }

    static BookingCalendarProperties closed(List<LocalDate> dates, Set<DayOfWeek> weekdays) {
        return new BookingCalendarProperties(90, Duration.ofHours(2), dates, weekdays, 3, 120);
    }

    static BookingCalendarProperties leadTime(Duration leadTime) {
        return new BookingCalendarProperties(90, leadTime, List.of(), Set.of(), 3, 120);
    }

    /** The real settings with short-notice visits priced (null in settings.json). */
    static BusinessSettings withShortNotice(BusinessSettings base, Long shortNoticePaise) {
        Visits v = base.visits();
        return with(
                base,
                new Visits(
                        v.timeSlots(),
                        v.freeFromDaysAhead(),
                        shortNoticePaise,
                        v.sameDayPaise(),
                        v.freeRescheduleHours(),
                        v.slotCapacity()),
                base.features(),
                base.storage());
    }

    /** The real settings with same-day visits switched on or off. */
    static BusinessSettings withSameDay(BusinessSettings base, boolean sameDay) {
        Features f = base.features();
        return with(
                base,
                base.visits(),
                new Features(
                        f.groupBooking(),
                        f.customPlan(),
                        f.packing(),
                        sameDay,
                        f.earlyBird(),
                        f.referral(),
                        f.onlinePayment(),
                        f.googleLogin()),
                base.storage());
    }

    static BusinessSettings withStorage(BusinessSettings base, int includedDays, int maxWeeks) {
        Storage s = base.storage();
        return with(
                base,
                base.visits(),
                base.features(),
                new Storage(includedDays, s.extraWeekPaise(), maxWeeks, s.reminderDaysBeforeEnd()));
    }

    private static BusinessSettings with(
            BusinessSettings b, Visits visits, Features features, Storage storage) {
        return new BusinessSettings(
                b.business(),
                b.contact(),
                b.support(),
                b.locations(),
                b.itemPrices(),
                b.items(),
                b.plans(),
                b.packing(),
                storage,
                visits,
                b.discounts(),
                b.cancellation(),
                b.tax(),
                b.damageCover(),
                features,
                b.unconfirmed());
    }
}
