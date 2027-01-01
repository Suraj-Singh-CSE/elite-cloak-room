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
 * One line of the price breakdown worked out by the server: a row of {@code booking_price_lines}.
 * The amount is always the unit price times the quantity; discounts have a negative unit price. The
 * lines of a booking are replaced as a whole when it is priced again.
 */
@Entity
@Immutable
@Table(name = "booking_price_lines")
public class BookingPriceLine {

    @Id private UUID id;

    @Column(nullable = false)
    private UUID bookingId;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PriceLineKind kind;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false)
    private long unitPaise;

    @Column(nullable = false)
    private long amountPaise;

    /** For Hibernate only. */
    protected BookingPriceLine() {}

    /**
     * @param position order on the screen, from 0
     * @param label the text of the line, such as {@code Basic Plan · 60 days}
     * @param unitPaise negative for a discount
     */
    public BookingPriceLine(
            UUID bookingId,
            int position,
            PriceLineKind kind,
            String label,
            int quantity,
            long unitPaise) {
        this.id = UUID.randomUUID();
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.position = position;
        this.kind = Objects.requireNonNull(kind, "kind");
        this.label = Objects.requireNonNull(label, "label");
        this.quantity = quantity;
        this.unitPaise = unitPaise;
        this.amountPaise = Math.multiplyExact(unitPaise, (long) quantity);
    }

    public UUID getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public int getPosition() {
        return position;
    }

    public PriceLineKind getKind() {
        return kind;
    }

    public String getLabel() {
        return label;
    }

    public int getQuantity() {
        return quantity;
    }

    public long getUnitPaise() {
        return unitPaise;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    @Override
    public String toString() {
        return "BookingPriceLine[id=" + id + ", bookingId=" + bookingId + ", kind=" + kind + "]";
    }
}
