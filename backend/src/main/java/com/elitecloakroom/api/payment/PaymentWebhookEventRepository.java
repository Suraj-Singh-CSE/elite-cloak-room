package com.elitecloakroom.api.payment;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * The log of verified webhooks, for idempotency: {@link #recordIfNew} stores an event in one
 * statement and says whether it was new, so two copies of one event that arrive together are
 * handled once. Rows are never deleted by the API.
 */
public interface PaymentWebhookEventRepository extends Repository<PaymentWebhookEvent, Long> {

    PaymentWebhookEvent save(PaymentWebhookEvent event);

    Optional<PaymentWebhookEvent> findByProviderAndProviderEventId(
            PaymentProvider provider, String providerEventId);

    /**
     * Stores a Razorpay event unless one with the same event id is stored already.
     *
     * @return 1 if the event is new and must be handled, 0 if it was seen before
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value =
                    "insert into payment_webhook_events (provider, provider_event_id, event_type,"
                            + " received_at, payload_sha256) values ('RAZORPAY', :eventId,"
                            + " :eventType, :receivedAt, :payloadSha256)"
                            + " on conflict (provider, provider_event_id) do nothing",
            nativeQuery = true)
    int recordIfNew(
            @Param("eventId") String providerEventId,
            @Param("eventType") String eventType,
            @Param("payloadSha256") byte[] payloadSha256,
            @Param("receivedAt") Instant receivedAt);
}
