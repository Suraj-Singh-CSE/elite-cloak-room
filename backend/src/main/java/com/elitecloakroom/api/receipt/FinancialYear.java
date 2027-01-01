package com.elitecloakroom.api.receipt;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;

/**
 * The Indian financial year, 1 April to 31 March, written like {@code 2026-27}. Receipt numbers
 * start again at 1 in each.
 */
public final class FinancialYear {

    private FinancialYear() {}

    /** The financial year of a moment, by its date in {@code zone} (Asia/Kolkata). */
    public static String of(Instant instant, ZoneId zone) {
        return of(LocalDate.ofInstant(instant, zone));
    }

    public static String of(LocalDate date) {
        int start =
                date.getMonth().compareTo(Month.APRIL) >= 0 ? date.getYear() : date.getYear() - 1;
        return start + "-" + String.format("%02d", (start + 1) % 100);
    }
}
