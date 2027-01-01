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
 * One line of the price of a {@link BookingCharge}, such as "4 weeks × ₹149" (D4): a row of {@code
 * booking_charge_lines}. Written once with the charge; never negative.
 */
@Entity
@Immutable
@Table(name = "booking_charge_lines")
public class BookingChargeLine {

    @Id private UUID id;

    @Column(nullable = false)
    private UUID chargeId;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChargeLineKind kind;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false)
    private long unitPaise;

    @Column(nullable = false)
    private long amountPaise;

    /** For Hibernate only. */
    protected BookingChargeLine() {}

    /**
     * @param position order on the screen, from 0
     * @param unitPaise 0 or more
     */
    public BookingChargeLine(
            UUID chargeId,
            int position,
            ChargeLineKind kind,
            String label,
            int quantity,
            long unitPaise) {
        if (unitPaise < 0) {
            throw new IllegalArgumentException("A charge has no discount lines");
        }
        this.id = UUID.randomUUID();
        this.chargeId = Objects.requireNonNull(chargeId, "chargeId");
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

    public UUID getChargeId() {
        return chargeId;
    }

    public int getPosition() {
        return position;
    }

    public ChargeLineKind getKind() {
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
}
