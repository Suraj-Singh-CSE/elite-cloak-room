package com.elitecloakroom.api.receipt;

import com.elitecloakroom.api.payment.PaymentMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * A payment receipt (D10, D16): a row of {@code receipts}. Not a GST tax invoice: the GST details
 * of the business are not confirmed. Everything it shows is frozen when it is issued; the row never
 * changes (a trigger refuses it). Made only by {@link Receipts#issueFor}.
 *
 * <p>No phone, email, address, card or UPI id: only the name of the payer.
 */
@Entity
@Immutable
@Table(name = "receipts")
public class Receipt {

    public static final String PREFIX = "RCPT-";

    @Id private UUID id;

    @Column(nullable = false)
    private UUID paymentId;

    @Column(nullable = false)
    private String financialYear;

    @Column(nullable = false)
    private int sequence;

    @Column(nullable = false)
    private String number;

    @Column(nullable = false)
    private Instant issuedAt;

    @Column(nullable = false)
    private String bookingReference;

    @Column(nullable = false)
    private String payerName;

    private LocalDate serviceFrom;

    private LocalDate serviceTo;

    @Column(nullable = false)
    private long subtotalPaise;

    @Column(nullable = false)
    private long discountPaise;

    @Column(nullable = false)
    private long amountPaise;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;

    @Column(nullable = false)
    private Instant paidAt;

    /** For Hibernate only. */
    protected Receipt() {}

    Receipt(
            UUID paymentId,
            String financialYear,
            int sequence,
            Instant issuedAt,
            String bookingReference,
            String payerName,
            LocalDate serviceFrom,
            LocalDate serviceTo,
            long subtotalPaise,
            long discountPaise,
            PaymentMethod paymentMethod,
            Instant paidAt) {
        this.id = UUID.randomUUID();
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId");
        this.financialYear = Objects.requireNonNull(financialYear, "financialYear");
        this.sequence = sequence;
        this.number = number(financialYear, sequence);
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        this.bookingReference = Objects.requireNonNull(bookingReference, "bookingReference");
        this.payerName = Objects.requireNonNull(payerName, "payerName");
        this.serviceFrom = serviceFrom;
        this.serviceTo = serviceTo;
        this.subtotalPaise = subtotalPaise;
        this.discountPaise = discountPaise;
        this.amountPaise = Math.subtractExact(subtotalPaise, discountPaise);
        this.currency = "INR";
        this.paymentMethod = paymentMethod;
        this.paidAt = Objects.requireNonNull(paidAt, "paidAt");
    }

    /** Such as {@code RCPT-2026-27-000001}. */
    static String number(String financialYear, int sequence) {
        return PREFIX + financialYear + "-" + String.format("%06d", sequence);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public String getFinancialYear() {
        return financialYear;
    }

    public int getSequence() {
        return sequence;
    }

    /** The receipt number shown to the student, such as {@code RCPT-2026-27-000001}. */
    public String getNumber() {
        return number;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public String getBookingReference() {
        return bookingReference;
    }

    public String getPayerName() {
        return payerName;
    }

    public LocalDate getServiceFrom() {
        return serviceFrom;
    }

    public LocalDate getServiceTo() {
        return serviceTo;
    }

    public long getSubtotalPaise() {
        return subtotalPaise;
    }

    public long getDiscountPaise() {
        return discountPaise;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Receipt that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** The number and ids only, never the name. */
    @Override
    public String toString() {
        return "Receipt[id=" + id + ", number=" + number + ", paymentId=" + paymentId + "]";
    }
}
