package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.web.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Razorpay's webhook: a call from Razorpay's servers, not from a browser. So it has no access token
 * (an {@code Authorization} header is ignored), no {@code Origin} check and no CORS: {@code
 * SecurityConfiguration} opens it and refuses it to every website. What makes it safe is the
 * signature.
 *
 * <ol>
 *   <li>The raw body (at most 64 KB, the limit of every request) is read as bytes.
 *   <li>{@code X-Razorpay-Signature} must be the HMAC-SHA256 of exactly those bytes with {@code
 *       RAZORPAY_WEBHOOK_SECRET}, compared in constant time, before the body is read as JSON.
 *       Missing, repeated or wrong: 400, the audit event {@code WEBHOOK_REJECTED}, nothing stored.
 *   <li>{@code X-Razorpay-Event-Id} makes a repeated event a no-op (200).
 * </ol>
 *
 * <p>Answers 200 for every signed event that was handled or ignored, and 5xx only when the server
 * failed, so that Razorpay tries again.
 */
@RestController
@Tag(name = "Payments")
public class RazorpayWebhookController {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookController.class);

    public static final String PATH = "/api/v1/payments/razorpay/webhook";

    static final String SIGNATURE_HEADER = "X-Razorpay-Signature";
    static final String EVENT_ID_HEADER = "X-Razorpay-Event-Id";

    /** The form of {@code payment_webhook_events.provider_event_id}. */
    private static final Pattern EVENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private static final byte[] EMPTY = new byte[0];

    private final RazorpayCredentials credentials;
    private final RazorpayWebhookService service;
    private final RateLimiter rateLimiter;
    private final AuditLog audit;
    private final PaymentProperties properties;

    RazorpayWebhookController(
            RazorpayCredentials credentials,
            RazorpayWebhookService service,
            RateLimiter rateLimiter,
            AuditLog audit,
            PaymentProperties properties) {
        this.credentials = credentials;
        this.service = service;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.properties = properties;
    }

    @Operation(
            summary = "Razorpay webhook (for Razorpay only)",
            description =
                    "Signed with X-Razorpay-Signature. 200 when handled, ignored or repeated; 400"
                            + " for a missing or wrong signature; 503 while the webhook secret is"
                            + " not set.")
    @PostMapping(path = PATH)
    public ResponseEntity<Void> receive(
            @RequestBody(required = false) byte[] body, HttpServletRequest request) {
        if (!credentials.canCheckWebhooks()) {
            throw PaymentException.unavailable();
        }
        InetAddress ip = ClientIp.ofOrNull(request);
        if (ip != null) {
            RateLimitDecision limit =
                    rateLimiter.check(
                            "razorpay-webhook-ip",
                            ClientIp.rateLimitSubject(ip),
                            properties.webhookPerIpPerMinute(),
                            Duration.ofMinutes(1));
            if (!limit.allowed()) {
                throw PaymentException.tooManyAttempts(limit.retryAfter());
            }
        }
        byte[] raw = body == null ? EMPTY : body;
        String signature = single(request, SIGNATURE_HEADER);
        if (signature == null) {
            throw rejected(request, ip, "missing-signature");
        }
        if (!RazorpaySignatures.webhookValid(raw, signature, credentials.webhookSecret())) {
            throw rejected(request, ip, "bad-signature");
        }
        String eventId = single(request, EVENT_ID_HEADER);
        if (eventId == null || !EVENT_ID.matcher(eventId).matches()) {
            throw rejected(request, ip, "bad-event-id");
        }
        service.handle(eventId, raw);
        return ResponseEntity.ok().build();
    }

    /** Exactly one value, or {@code null}. */
    private static String single(HttpServletRequest request, String name) {
        List<String> values = Collections.list(request.getHeaders(name));
        return values.size() == 1 ? values.getFirst() : null;
    }

    /** Audited without the body, the signature or the headers: only why and from where. */
    private PaymentException rejected(HttpServletRequest request, InetAddress ip, String reason) {
        audit.record(
                AuditEventType.WEBHOOK_REJECTED,
                null,
                ip,
                request.getHeader(HttpHeaders.USER_AGENT),
                Map.of("source", "webhook", "reason", reason));
        log.warn("Razorpay webhook refused. reason={}", reason);
        return PaymentException.webhookRejected();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> refused(PaymentException refused, HttpServletRequest request) {
        return PaymentErrors.answer(refused, request);
    }
}
