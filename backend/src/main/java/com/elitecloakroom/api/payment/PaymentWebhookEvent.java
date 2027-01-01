package com.elitecloakroom.api.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;

/**
 * A Razorpay webhook whose signature was valid: a row of {@code payment_webhook_events}, one per
 * event id, so a repeated event is handled once. Only the SHA-256 of the body is kept, never the
 * body: it has the student's personal data. A webhook with a wrong signature is not stored here but
 * in the audit log ({@code WEBHOOK_REJECTED}).
 */
@Entity
@Table(name = "payment_webhook_events")
public class PaymentWebhookEvent {

    public static final int SHA256_LENGTH = 32;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private PaymentProvider provider;

    @Column(nullable = false, updatable = false)
    private String providerEventId;

    @Column(nullable = false, updatable = false)
    private String eventType;

    @Column(nullable = false, updatable = false)
    private Instant receivedAt;

    private Instant processedAt;

    @Enumerated(EnumType.STRING)
    private WebhookOutcome outcome;

    @Column(nullable = false, updatable = false)
    private byte[] payloadSha256;

    /** For Hibernate only. */
    protected PaymentWebhookEvent() {}

    /**
     * @param providerEventId the X-Razorpay-Event-Id header
     * @param eventType such as {@code payment.captured}
     * @param payloadSha256 SHA-256 of the raw body, 32 bytes
     */
    public PaymentWebhookEvent(
            String providerEventId, String eventType, byte[] payloadSha256, Instant receivedAt) {
        if (payloadSha256 == null || payloadSha256.length != SHA256_LENGTH) {
            throw new IllegalArgumentException("payloadSha256 must be 32 bytes");
        }
        this.provider = PaymentProvider.RAZORPAY;
        this.providerEventId = Objects.requireNonNull(providerEventId, "providerEventId");
        this.eventType = Objects.requireNonNull(eventType, "eventType");
        this.payloadSha256 = payloadSha256.clone();
        this.receivedAt = Objects.requireNonNull(receivedAt, "receivedAt");
    }

    public void markProcessed(WebhookOutcome outcome, Instant now) {
        if (this.outcome != null) {
            throw new IllegalStateException("The event was already handled");
        }
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.processedAt = Objects.requireNonNull(now, "now");
    }

    public Long getId() {
        return id;
    }

    public PaymentProvider getProvider() {
        return provider;
    }

    public String getProviderEventId() {
        return providerEventId;
    }

    public String getEventType() {
        return eventType;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public WebhookOutcome getOutcome() {
        return outcome;
    }

    public byte[] getPayloadSha256() {
        return payloadSha256.clone();
    }

    /** Whether a body has the same hash as the one stored. */
    public boolean hasPayloadSha256(byte[] sha256) {
        return Arrays.equals(payloadSha256, sha256);
    }

    @Override
    public String toString() {
        return "PaymentWebhookEvent[id="
                + id
                + ", type="
                + eventType
                + ", outcome="
                + outcome
                + "]";
    }
}
