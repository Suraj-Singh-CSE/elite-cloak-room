package com.elitecloakroom.api.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * An item a student stores: a row of {@code booking_items}. Written once with the booking's price;
 * when the booking is priced again, its items are deleted and written again.
 */
@Entity
@Immutable
@Table(name = "booking_items")
public class BookingItem {

    public static final int MAX_QUANTITY = 20;

    @Id private UUID id;

    @Column(nullable = false)
    private UUID bookingId;

    @Column(nullable = false)
    private String itemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingItemSource source;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false)
    private long unitPricePaise;

    /** For Hibernate only. */
    protected BookingItem() {}

    /**
     * @param itemId an id of {@code items} in settings.json, such as {@code cycle}
     * @param quantity from 1 to {@value #MAX_QUANTITY}
     * @param unitPricePaise the price of one item now; 0 for {@link
     *     BookingItemSource#PLAN_INCLUDED}
     */
    public BookingItem(
            UUID bookingId,
            String itemId,
            BookingItemSource source,
            int quantity,
            long unitPricePaise) {
        this.id = UUID.randomUUID();
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.itemId = Objects.requireNonNull(itemId, "itemId");
        this.source = Objects.requireNonNull(source, "source");
        this.quantity = quantity;
        this.unitPricePaise = unitPricePaise;
    }

    public UUID getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public String getItemId() {
        return itemId;
    }

    public BookingItemSource getSource() {
        return source;
    }

    public int getQuantity() {
        return quantity;
    }

    public long getUnitPricePaise() {
        return unitPricePaise;
    }

    @Override
    public String toString() {
        return "BookingItem[id=" + id + ", bookingId=" + bookingId + "]";
    }
}
