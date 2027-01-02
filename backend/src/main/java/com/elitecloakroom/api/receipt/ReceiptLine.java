package com.elitecloakroom.api.receipt;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * One frozen line of a {@link Receipt}: description, quantity, rate and amount (D16). A discount is
 * negative. Never changed or deleted.
 */
@Entity
@Immutable
@Table(name = "receipt_lines")
public class ReceiptLine {

    @Id private UUID id;

    @Column(nullable = false)
    private UUID receiptId;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false)
    private long unitPaise;

    @Column(nullable = false)
    private long amountPaise;

    /** For Hibernate only. */
    protected ReceiptLine() {}

    ReceiptLine(UUID receiptId, int position, String label, int quantity, long unitPaise) {
        this.id = UUID.randomUUID();
        this.receiptId = Objects.requireNonNull(receiptId, "receiptId");
        this.position = position;
        this.label = Objects.requireNonNull(label, "label");
        this.quantity = quantity;
        this.unitPaise = unitPaise;
        this.amountPaise = Math.multiplyExact(unitPaise, (long) quantity);
    }

    public UUID getId() {
        return id;
    }

    public UUID getReceiptId() {
        return receiptId;
    }

    public int getPosition() {
        return position;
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
