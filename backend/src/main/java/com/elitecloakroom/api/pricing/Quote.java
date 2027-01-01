package com.elitecloakroom.api.pricing;

import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.PriceLineKind;
import java.util.List;
import java.util.Objects;

/**
 * A price worked out by {@link PricingEngine}. All amounts are whole paise. The total is always the
 * sum of the lines and the subtotal minus the discount.
 *
 * @param lines the breakdown in the order of the screen (C5) and the invoice (D16)
 * @param items what the booking stores: the items of the plan (price 0) and the add-ons
 * @param subtotalPaise the sum of the lines that are not discounts
 * @param discountPaise the sum of the discount lines, as a positive number; never above the
 *     subtotal
 * @param totalPaise what the student pays
 * @param storageDays the days of storage of the plan (storage.includedDays), for {@code
 *     bookings.storage_days}; extra weeks are counted apart
 * @param settingsVersion SHA-256 in hex of the settings the price was worked out with
 */
public record Quote(
        List<Line> lines,
        List<Item> items,
        long subtotalPaise,
        long discountPaise,
        long totalPaise,
        int storageDays,
        String settingsVersion) {

    public Quote {
        lines = List.copyOf(lines);
        items = List.copyOf(items);
        Objects.requireNonNull(settingsVersion, "settingsVersion");
    }

    /**
     * One line of the breakdown. The amount is the unit price times the quantity; a discount has a
     * negative unit price.
     */
    public record Line(PriceLineKind kind, String label, int quantity, long unitPaise) {

        public Line {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(label, "label");
        }

        public long amountPaise() {
            return Math.multiplyExact(unitPaise, (long) quantity);
        }
    }

    /** An item the booking stores, with the price of one at the time of the quote. */
    public record Item(String itemId, BookingItemSource source, int quantity, long unitPricePaise) {

        public Item {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(source, "source");
        }
    }
}
