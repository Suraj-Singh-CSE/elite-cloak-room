package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.web.ClientIp;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Paying for a booking with Razorpay's checkout. Both addresses need an access token in {@code
 * Authorization: Bearer} (every address does unless {@code SecurityConfiguration} opens it) and
 * work only on a booking of the caller.
 */
@RestController
@Tag(name = "Payments")
public class PaymentController {

    public static final String START = "/api/v1/bookings/{bookingId}/payments";
    public static final String VERIFY = "/api/v1/bookings/{bookingId}/payments/verify";

    private final PaymentService service;

    PaymentController(PaymentService service) {
        this.service = service;
    }

    /** The answer of the checkout's {@code handler}, as Razorpay names it. */
    public record VerifyRequest(
            @JsonProperty("razorpay_order_id") @NotNull @Size(max = 64) String orderId,
            @JsonProperty("razorpay_payment_id") @NotNull @Size(max = 64) String paymentId,
            @JsonProperty("razorpay_signature") @NotNull @Size(max = 128) String signature) {

        @Override
        public String toString() {
            return "VerifyRequest[hidden]";
        }
    }

    /** {@code processing} until the webhook has confirmed the booking, then {@code confirmed}. */
    public record VerifyAnswer(String status) {}

    @Operation(
            summary = "Start paying for a booking",
            description =
                    "Makes a Razorpay order for exactly the total of the booking that the server"
                            + " priced, or gives back the open order of the same amount. Answers"
                            + " what the checkout needs. 404 for a booking that is not yours, 409"
                            + " booking-not-payable, quote-expired or payment-in-progress, 429"
                            + " too-many-attempts, 503 payments-unavailable or"
                            + " payment-provider-unavailable.")
    @PostMapping(path = START)
    public PaymentService.StartedPayment start(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID bookingId,
            HttpServletRequest request) {
        return service.startPayment(
                user.id(),
                bookingId,
                ClientIp.ofOrNull(request),
                request.getHeader(HttpHeaders.USER_AGENT));
    }

    @Operation(
            summary = "Check the answer of the checkout",
            description =
                    "Checks the signature of the checkout's answer for an order of this booking."
                            + " Never confirms the booking: only Razorpay's signed webhook does."
                            + " Answers {status: processing | confirmed}. 400"
                            + " payment-not-verified, 404, 429, 503 payments-unavailable.")
    @PostMapping(path = VERIFY, consumes = MediaType.APPLICATION_JSON_VALUE)
    public VerifyAnswer verify(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID bookingId,
            @Valid @RequestBody VerifyRequest body,
            HttpServletRequest request) {
        PaymentService.CheckoutStatus status =
                service.verifyCheckout(
                        user.id(),
                        bookingId,
                        body.orderId(),
                        body.paymentId(),
                        body.signature(),
                        ClientIp.ofOrNull(request),
                        request.getHeader(HttpHeaders.USER_AGENT));
        return new VerifyAnswer(status.name().toLowerCase(Locale.ROOT));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> refused(PaymentException refused, HttpServletRequest request) {
        return PaymentErrors.answer(refused, request);
    }
}
