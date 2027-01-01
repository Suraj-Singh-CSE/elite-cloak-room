package com.elitecloakroom.api.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A Razorpay order made for a booking, and what became of it: a row of {@code payments}. A booking
 * may have several, one per try. A payment is either for the booking itself ({@link #getChargeId()}
 * is {@code null}, the amount is the booking's total) or for one {@link
 * com.elitecloakroom.api.booking.BookingCharge} of the same booking (the database checks that the
 * charge belongs to that booking). Holds ids, amounts and the kind of method only: never a card
 * number, a UPI id, a name, a phone number or a raw answer of Razorpay.
 *
 * <p>Nothing here calls Razorpay or checks a signature: {@link PaymentService} and {@link
 * RazorpayWebhookService} do (part 3.4). The status changes only from the signed webhook; the
 * checkout may only record the payment id. The database checks the id formats, that a captured
 * payment has a payment id and a capture time, and the refunded amount.
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id private UUID id;

    /** Optimistic locking. Null until the row is stored. */
    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private UUID bookingId;

    /** The charge this pays, or {@code null} for the booking itself. */
    @Column(updatable = false)
    private UUID chargeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private PaymentProvider provider;

    @Column(nullable = false, updatable = false)
    private String providerOrderId;

    private String providerPaymentId;

    @Column(nullable = false, updatable = false)
    private long amountPaise;

    @Column(nullable = false)
    private long refundedPaise;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Enumerated(EnumType.STRING)
    private PaymentMethod method;

    private String failureReason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant capturedAt;

    /** For Hibernate only. */
    protected Payment() {}

    /**
     * A Razorpay order that was just made.
     *
     * @param providerOrderId the order id from Razorpay ({@code order_...})
     * @param amountPaise the total of the booking, more than 0
     */
    public Payment(UUID bookingId, String providerOrderId, long amountPaise, Instant now) {
        this(bookingId, null, providerOrderId, amountPaise, now);
    }

    /**
     * A Razorpay order that was just made for a charge of a booking (extend storage, a later
     * return).
     *
     * @param bookingId the booking of the charge
     * @param chargeId the charge, which must belong to that booking
     * @param amountPaise the amount of the charge, more than 0
     */
    public static Payment forCharge(
            UUID bookingId, UUID chargeId, String providerOrderId, long amountPaise, Instant now) {
        return new Payment(
                bookingId,
                Objects.requireNonNull(chargeId, "chargeId"),
                providerOrderId,
                amountPaise,
                now);
    }

    private Payment(
            UUID bookingId, UUID chargeId, String providerOrderId, long amountPaise, Instant now) {
        if (amountPaise <= 0) {
            throw new IllegalArgumentException("A payment must be more than 0");
        }
        this.id = UUID.randomUUID();
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.chargeId = chargeId;
        this.provider = PaymentProvider.RAZORPAY;
        this.providerOrderId = Objects.requireNonNull(providerOrderId, "providerOrderId");
        this.amountPaise = amountPaise;
        this.currency = "INR";
        this.status = PaymentStatus.CREATED;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * From a checkout answer whose signature was verified: the payment id, before the webhook says
     * what became of it. The status does not change, so this never confirms anything. Does nothing
     * once a payment id is known or the status has moved on.
     *
     * @return whether the id was recorded
     */
    public boolean recordCheckoutPaymentId(String providerPaymentId, Instant now) {
        Objects.requireNonNull(providerPaymentId, "providerPaymentId");
        if (this.providerPaymentId != null || status != PaymentStatus.CREATED) {
            return false;
        }
        this.providerPaymentId = providerPaymentId;
        touch(now);
        return true;
    }

    /** From a verified webhook: the payment was authorised but not captured yet. */
    public void markAuthorized(String providerPaymentId, PaymentMethod method, Instant now) {
        requireStatus(PaymentStatus.CREATED, PaymentStatus.FAILED);
        this.providerPaymentId = Objects.requireNonNull(providerPaymentId, "providerPaymentId");
        this.method = method;
        this.status = PaymentStatus.AUTHORIZED;
        touch(now);
    }

    /** From a verified webhook: the money was taken. */
    public void markCaptured(String providerPaymentId, PaymentMethod method, Instant now) {
        requireStatus(PaymentStatus.CREATED, PaymentStatus.AUTHORIZED, PaymentStatus.FAILED);
        this.providerPaymentId = Objects.requireNonNull(providerPaymentId, "providerPaymentId");
        this.method = method;
        this.failureReason = null;
        this.status = PaymentStatus.CAPTURED;
        this.capturedAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    /**
     * From a verified webhook: the try failed.
     *
     * @param providerPaymentId the payment id, or {@code null} if Razorpay sent none
     * @param reason a short reason without personal data (no card or phone numbers), or {@code
     *     null}
     */
    public void markFailed(String providerPaymentId, String reason, Instant now) {
        requireStatus(PaymentStatus.CREATED, PaymentStatus.AUTHORIZED, PaymentStatus.FAILED);
        if (providerPaymentId != null) {
            this.providerPaymentId = providerPaymentId;
        }
        this.failureReason = reason;
        this.status = PaymentStatus.FAILED;
        touch(now);
    }

    /**
     * Records a refund. The whole amount makes it {@link PaymentStatus#REFUNDED}, less makes it
     * {@link PaymentStatus#PARTIALLY_REFUNDED}.
     *
     * @param totalRefundedPaise everything refunded so far, not only this refund
     */
    public void markRefunded(long totalRefundedPaise, Instant now) {
        requireStatus(PaymentStatus.CAPTURED, PaymentStatus.PARTIALLY_REFUNDED);
        if (totalRefundedPaise <= refundedPaise || totalRefundedPaise > amountPaise) {
            throw new IllegalArgumentException("The refunded amount is not consistent");
        }
        this.refundedPaise = totalRefundedPaise;
        this.status =
                totalRefundedPaise == amountPaise
                        ? PaymentStatus.REFUNDED
                        : PaymentStatus.PARTIALLY_REFUNDED;
        touch(now);
    }

    private void requireStatus(PaymentStatus... allowed) {
        for (PaymentStatus candidate : allowed) {
            if (status == candidate) {
                return;
            }
        }
        throw new IllegalStateException("The payment is " + status);
    }

    private void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    /** The charge this payment is for, or {@code null} if it pays the booking itself. */
    public UUID getChargeId() {
        return chargeId;
    }

    /** Whether this pays a charge rather than the booking itself. */
    public boolean isForCharge() {
        return chargeId != null;
    }

    public PaymentProvider getProvider() {
        return provider;
    }

    public String getProviderOrderId() {
        return providerOrderId;
    }

    public String getProviderPaymentId() {
        return providerPaymentId;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public long getRefundedPaise() {
        return refundedPaise;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Payment that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** Our IDs and the status only; the Razorpay ids stay out of the log. */
    @Override
    public String toString() {
        return "Payment[id=" + id + ", bookingId=" + bookingId + ", status=" + status + "]";
    }
}
