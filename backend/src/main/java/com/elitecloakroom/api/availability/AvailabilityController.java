package com.elitecloakroom.api.availability;

import com.elitecloakroom.api.availability.SlotAvailability.Day;
import com.elitecloakroom.api.availability.SlotAvailability.Slot;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.web.ErrorReason;
import com.elitecloakroom.api.web.Problems;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The calendar of the pick-up (C3) and return (C4) screens. Needs an access token: only a logged-in
 * student books.
 *
 * <p>Places left are shown as levels, never as numbers: {@code AVAILABLE}, {@code FEW_LEFT} (at
 * most {@code app.booking.few-left-threshold} left) or {@code FULL}, and only for a slot that can
 * be booked. Exact counts would tell anyone with an account how many bookings the business has, day
 * by day; the design needs no more than "Few left" and "Full".
 */
@RestController
@Tag(name = "Booking")
public class AvailabilityController {

    public static final String PATH = "/api/v1/availability";

    /** Dates further than this from today are refused, so no date arithmetic can overflow. */
    static final int MAX_DAYS_FROM_TODAY = 730;

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final String INVALID_DETAIL = "Some parameters are not valid.";

    private final SlotAvailability availability;
    private final VisitCalendar calendar;
    private final RateLimiter rateLimiter;
    private final BookingCalendarProperties properties;
    private final Clock clock;

    AvailabilityController(
            SlotAvailability availability,
            VisitCalendar calendar,
            RateLimiter rateLimiter,
            BookingCalendarProperties properties,
            Clock clock) {
        this.availability = availability;
        this.calendar = calendar;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.clock = clock;
    }

    /** What a slot chip shows. */
    public enum ShownState {
        AVAILABLE,
        FEW_LEFT,
        FULL,
        PAST,
        CLOSED,
        TOO_SOON,
        OUTSIDE_WINDOW
    }

    /** A time slot of settings.json; times as HH:mm in Asia/Kolkata, as in settings.json. */
    public record TimeSlotResponse(
            String id,
            @JsonFormat(pattern = "HH:mm") LocalTime start,
            @JsonFormat(pattern = "HH:mm") LocalTime end) {}

    public record SlotResponse(String id, ShownState state) {}

    /**
     * One date.
     *
     * @param state the best state of its slots, or why the date cannot be booked
     * @param daysAhead days from today in Asia/Kolkata, for the early-bird and notice labels
     * @param notice {@code SAME_DAY}, {@code SHORT_NOTICE} or {@code FREE}; null for a past date.
     *     What each costs comes from the price of the booking, not from here
     * @param sameDay the date is today
     * @param tooSoon the notice rules refuse the date
     * @param closed a closed date or weekday
     * @param insideIncludedDays returns only: within the included storage days
     * @param extraWeeks returns only: the extra weeks a return on this date needs
     */
    public record DateResponse(
            LocalDate date,
            ShownState state,
            long daysAhead,
            NoticeKind notice,
            boolean sameDay,
            boolean tooSoon,
            boolean closed,
            Boolean insideIncludedDays,
            Integer extraWeeks,
            List<SlotResponse> slots) {}

    /**
     * @param firstDate the first date the window and the notice rules allow (closed dates aside)
     * @param lastDate the last date of the window
     * @param includedUntil returns only: the last included storage day
     */
    public record AvailabilityResponse(
            VisitKind kind,
            String timeZone,
            LocalDate today,
            LocalDate from,
            LocalDate to,
            LocalDate pickupDate,
            LocalDate firstDate,
            LocalDate lastDate,
            LocalDate includedUntil,
            List<TimeSlotResponse> timeSlots,
            List<DateResponse> dates) {}

    /** One parameter that is not valid; the value is never repeated. */
    record ParameterProblem(String field, String message) {}

    @Operation(
            summary = "Dates and time slots for a pick-up or a return (C3, C4)",
            description =
                    "kind=PICKUP|RETURN, from and to (YYYY-MM-DD, at most 62 days), and pickupDate"
                            + " for a return. Each date has its facts and the state of each slot;"
                            + " places left only as AVAILABLE, FEW_LEFT or FULL. 400 invalid with"
                            + " errors, 429 too-many-attempts with Retry-After.")
    @GetMapping(path = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> availability(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(name = "kind", required = false) String kind,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "pickupDate", required = false) String pickupDate,
            HttpServletRequest request) {
        RateLimitDecision limit =
                rateLimiter.check(
                        "availability-user",
                        user.id().toString(),
                        properties.availabilityPerUserPerMinute(),
                        Duration.ofMinutes(1));
        if (!limit.allowed()) {
            return tooManyRequests(limit.retryAfter(), request);
        }

        LocalDate today = calendar.today(clock.instant());
        List<ParameterProblem> problems = new ArrayList<>();
        VisitKind visitKind = kind(kind, problems);
        LocalDate start = date("from", from, today, problems);
        LocalDate end = date("to", to, today, problems);
        LocalDate pickup = null;
        if (visitKind == VisitKind.RETURN) {
            pickup = date("pickupDate", pickupDate, today, problems);
        } else if (visitKind == VisitKind.PICKUP && pickupDate != null) {
            problems.add(new ParameterProblem("pickupDate", "is only for a return"));
        }
        if (start != null && end != null) {
            if (end.isBefore(start)) {
                problems.add(new ParameterProblem("to", "must not be before from"));
            } else if (ChronoUnit.DAYS.between(start, end) + 1 > SlotAvailability.MAX_DAYS) {
                problems.add(
                        new ParameterProblem(
                                "to",
                                "must be at most "
                                        + SlotAvailability.MAX_DAYS
                                        + " days from from, both included"));
            }
        }
        if (!problems.isEmpty()) {
            return invalid(problems, request);
        }

        List<Day> days = availability.between(visitKind, start, end, pickup);
        LocalDate firstDate;
        LocalDate lastDate;
        LocalDate includedUntil = null;
        if (visitKind == VisitKind.PICKUP) {
            VisitCalendar.Window window = calendar.pickupWindow(clock.instant());
            firstDate = window.first();
            lastDate = window.last();
        } else {
            VisitCalendar.ReturnWindow window = calendar.returnWindow(pickup);
            LocalDate firstByNotice = calendar.firstBookableDate(clock.instant());
            firstDate = window.first().isAfter(firstByNotice) ? window.first() : firstByNotice;
            lastDate = window.last();
            includedUntil = window.includedUntil();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        new AvailabilityResponse(
                                visitKind,
                                calendar.zone().getId(),
                                today,
                                start,
                                end,
                                pickup,
                                firstDate,
                                lastDate,
                                includedUntil,
                                calendar.timeSlots().stream()
                                        .map(
                                                slot ->
                                                        new TimeSlotResponse(
                                                                slot.id(),
                                                                slot.start(),
                                                                slot.end()))
                                        .toList(),
                                days.stream().map(this::dateResponse).toList()));
    }

    private DateResponse dateResponse(Day day) {
        List<SlotResponse> slots =
                day.slots().stream()
                        .map(slot -> new SlotResponse(slot.slotId(), shown(slot)))
                        .toList();
        ShownState state = shown(day.state());
        if (state == ShownState.AVAILABLE
                && slots.stream().noneMatch(slot -> slot.state() == ShownState.AVAILABLE)) {
            state = ShownState.FEW_LEFT;
        }
        VisitCalendar.DateFacts facts = day.facts();
        return new DateResponse(
                facts.date(),
                state,
                facts.daysAhead(),
                facts.notice(),
                facts.daysAhead() == 0,
                facts.tooSoon(),
                facts.closed(),
                facts.insideIncludedDays(),
                facts.extraWeeks(),
                slots);
    }

    private ShownState shown(Slot slot) {
        if (slot.state() == SlotState.AVAILABLE
                && slot.remaining() <= properties.fewLeftThreshold()) {
            return ShownState.FEW_LEFT;
        }
        return shown(slot.state());
    }

    private static ShownState shown(SlotState state) {
        return ShownState.valueOf(state.name());
    }

    private static VisitKind kind(String value, List<ParameterProblem> problems) {
        if (value == null || value.isEmpty()) {
            problems.add(new ParameterProblem("kind", "is required"));
            return null;
        }
        for (VisitKind kind : VisitKind.values()) {
            if (kind.name().equals(value)) {
                return kind;
            }
        }
        problems.add(new ParameterProblem("kind", "must be PICKUP or RETURN"));
        return null;
    }

    private static LocalDate date(
            String field, String value, LocalDate today, List<ParameterProblem> problems) {
        if (value == null || value.isEmpty()) {
            problems.add(new ParameterProblem(field, "is required"));
            return null;
        }
        LocalDate date;
        try {
            date = ISO_DATE.matcher(value).matches() ? LocalDate.parse(value) : null;
        } catch (DateTimeParseException notADate) {
            date = null;
        }
        if (date == null) {
            problems.add(new ParameterProblem(field, "must be a date as YYYY-MM-DD"));
            return null;
        }
        if (Math.abs(ChronoUnit.DAYS.between(today, date)) > MAX_DAYS_FROM_TODAY) {
            problems.add(
                    new ParameterProblem(
                            field, "must be within " + MAX_DAYS_FROM_TODAY + " days of today"));
            return null;
        }
        return date;
    }

    private static ResponseEntity<ProblemDetail> invalid(
            List<ParameterProblem> problems, HttpServletRequest request) {
        ProblemDetail problem = Problems.create(HttpStatus.BAD_REQUEST, request);
        problem.setDetail(INVALID_DETAIL);
        problem.setProperty("reason", ErrorReason.INVALID.key());
        problem.setProperty("errors", problems);
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static ResponseEntity<ProblemDetail> tooManyRequests(
            Duration retryAfter, HttpServletRequest request) {
        long seconds = Math.max(1, retryAfter.toSeconds());
        ProblemDetail problem = Problems.create(HttpStatus.TOO_MANY_REQUESTS, request);
        problem.setProperty("reason", ErrorReason.TOO_MANY_ATTEMPTS.key());
        problem.setProperty("retryAfter", seconds);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                .body(problem);
    }
}
