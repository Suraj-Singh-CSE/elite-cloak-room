package com.elitecloakroom.api.availability;

/**
 * How far ahead a visit is booked, which decides its visit fee. The fee itself is the job of the
 * pricing engine (part 3.1): {@code visits.sameDayPaise}, {@code visits.shortNoticePaise} or free.
 */
public enum NoticeKind {
    /** The visit is today. */
    SAME_DAY,
    /** 1 day ahead up to the day before {@code visits.freeFromDaysAhead}. */
    SHORT_NOTICE,
    /** {@code visits.freeFromDaysAhead} days ahead or more. */
    FREE;

    static NoticeKind of(long daysAhead, int freeFromDaysAhead) {
        if (daysAhead <= 0) {
            return SAME_DAY;
        }
        return daysAhead < freeFromDaysAhead ? SHORT_NOTICE : FREE;
    }
}
