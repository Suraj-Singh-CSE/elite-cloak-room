package com.elitecloakroom.api.payment;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The few calls to the Razorpay API that the API needs, with Basic auth ({@code
 * key_id:key_secret}). Connects within {@code connect-timeout} (5 s) and waits {@code read-timeout}
 * (10 s) for an answer. A {@code POST} is never repeated by itself: a second order would be a
 * second order. A refund is safe to repeat because it sends {@code X-Refund-Idempotency}; a {@code
 * GET} is repeated once after a network error.
 *
 * <p>Nothing here logs a key, a header or an answer of Razorpay: only the operation, the status and
 * our own ids. An answer is read up to 64 KB and checked before it is used.
 */
public class RazorpayClient {

    private static final Logger log = LoggerFactory.getLogger(RazorpayClient.class);

    static final Pattern ORDER_ID = Pattern.compile("order_[A-Za-z0-9]{1,40}");
    static final Pattern PAYMENT_ID = Pattern.compile("pay_[A-Za-z0-9]{1,40}");
    static final Pattern REFUND_ID = Pattern.compile("rfnd_[A-Za-z0-9]{1,40}");
    static final String CURRENCY = "INR";

    /** Razorpay wants at least 10 characters. */
    static final String IDEMPOTENCY_HEADER = "X-Refund-Idempotency";

    private static final int MAX_ANSWER_BYTES = 64 * 1024;

    /** The receipt of an order is at most 40 characters at Razorpay. */
    private static final int MAX_RECEIPT = 40;

    private final RestClient rest;
    private final JsonMapper jsonMapper;

    /** A payment as Razorpay knows it, without personal data. */
    public record RazorpayPayment(
            String id,
            String orderId,
            long amountPaise,
            String currency,
            String status,
            String method) {}

    RazorpayClient(
            RazorpayCredentials credentials,
            Duration connectTimeout,
            Duration readTimeout,
            JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
        HttpClient http =
                HttpClient.newBuilder()
                        .connectTimeout(connectTimeout)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(readTimeout);
        RestClient.Builder builder =
                RestClient.builder()
                        .requestFactory(requests)
                        .baseUrl(credentials.baseUrl().toString())
                        .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        if (credentials.canMakeOrders()) {
            String basic =
                    Base64.getEncoder()
                            .encodeToString(
                                    concat(
                                            (credentials.keyId() + ":")
                                                    .getBytes(StandardCharsets.UTF_8),
                                            credentials.keySecret()));
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + basic);
        }
        this.rest = builder.build();
    }

    /**
     * Makes an order for exactly this amount (Orders API, {@code POST /v1/orders}), without partial
     * payments.
     *
     * @param amountPaise the total of the booking, worked out by the server
     * @param receipt the Booking ID, such as {@code ECR-7K3M9QXD}
     * @param bookingId our id, in the notes of the order
     * @return the order id ({@code order_...})
     */
    public String createOrder(long amountPaise, String receipt, UUID bookingId) {
        if (amountPaise <= 0) {
            throw new IllegalArgumentException("An order must be more than 0");
        }
        if (receipt == null || receipt.isEmpty() || receipt.length() > MAX_RECEIPT) {
            throw new IllegalArgumentException("A receipt has 1 to 40 characters");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", amountPaise);
        body.put("currency", CURRENCY);
        body.put("receipt", receipt);
        body.put("partial_payment", false);
        body.put("notes", Map.of("booking_id", Objects.requireNonNull(bookingId).toString()));

        JsonNode order = send(HttpMethod.POST, "/v1/orders", body, null, "create order");
        String id = text(order, "id");
        if (id == null
                || !ORDER_ID.matcher(id).matches()
                || longValue(order, "amount") != amountPaise
                || !CURRENCY.equals(text(order, "currency"))) {
            throw new RazorpayException("create order", "the answer is not the order asked for");
        }
        log.info("Razorpay order created. bookingId={} amountPaise={}", bookingId, amountPaise);
        return id;
    }

    /** The payment as Razorpay knows it ({@code GET /v1/payments/:id}), for reconciliation. */
    public RazorpayPayment fetchPayment(String paymentId) {
        requirePaymentId(paymentId);
        String path = "/v1/payments/" + paymentId;
        JsonNode payment;
        try {
            payment = send(HttpMethod.GET, path, null, null, "fetch payment");
        } catch (RazorpayException failed) {
            if (failed.status() != 0) {
                throw failed;
            }
            // A GET changes nothing, so one more try after a network error is safe.
            payment = send(HttpMethod.GET, path, null, null, "fetch payment");
        }
        if (!paymentId.equals(text(payment, "id"))) {
            throw new RazorpayException("fetch payment", "the answer is another payment");
        }
        return new RazorpayPayment(
                paymentId,
                text(payment, "order_id"),
                longValue(payment, "amount"),
                text(payment, "currency"),
                text(payment, "status"),
                text(payment, "method"));
    }

    /**
     * Refunds a captured payment ({@code POST /v1/payments/:id/refund}) at normal speed. The
     * idempotency key is made from the payment id and the amount, so calling this again for the
     * same payment, after a timeout or from a repeated webhook, never refunds twice.
     *
     * @return the refund id ({@code rfnd_...})
     */
    public String refund(String paymentId, long amountPaise, String reason) {
        requirePaymentId(paymentId);
        if (amountPaise <= 0) {
            throw new IllegalArgumentException("A refund must be more than 0");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", amountPaise);
        body.put("speed", "normal");
        body.put("notes", Map.of("reason", Objects.requireNonNull(reason, "reason")));
        JsonNode refund =
                send(
                        HttpMethod.POST,
                        "/v1/payments/" + paymentId + "/refund",
                        body,
                        idempotencyKey(paymentId, amountPaise),
                        "refund");
        String id = text(refund, "id");
        if (id == null || !REFUND_ID.matcher(id).matches()) {
            throw new RazorpayException("refund", "the answer is not a refund");
        }
        log.info("Razorpay refund started. amountPaise={} reason={}", amountPaise, reason);
        return id;
    }

    /** The same payment and amount always give the same key. */
    static String idempotencyKey(String paymentId, long amountPaise) {
        return "ecr-refund-" + paymentId + "-" + amountPaise;
    }

    private JsonNode send(
            HttpMethod method,
            String path,
            Map<String, Object> body,
            String idempotencyKey,
            String operation) {
        RestClient.RequestBodySpec request = rest.method(method).uri(path);
        if (idempotencyKey != null) {
            request.header(IDEMPOTENCY_HEADER, idempotencyKey);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON)
                    .body(jsonMapper.writeValueAsBytes(body));
        }
        try {
            return request.exchange(
                    (sent, answer) -> {
                        int status = answer.getStatusCode().value();
                        byte[] bytes = read(answer.getBody());
                        if (status < 200 || status > 299) {
                            // The body can describe the payment; it is not logged.
                            throw new RazorpayException(operation, status);
                        }
                        try {
                            return jsonMapper.readTree(bytes);
                        } catch (JacksonException notJson) {
                            throw new RazorpayException(operation, "the answer is not JSON");
                        }
                    });
        } catch (ResourceAccessException unreachable) {
            // Only the kind of failure: the message of the cause may repeat the address.
            throw new RazorpayException(
                    operation,
                    "no answer ("
                            + (unreachable.getCause() == null
                                    ? "network"
                                    : unreachable.getCause().getClass().getSimpleName())
                            + ")");
        }
    }

    private static byte[] read(InputStream body) throws IOException {
        byte[] bytes = body.readNBytes(MAX_ANSWER_BYTES + 1);
        if (bytes.length > MAX_ANSWER_BYTES) {
            throw new IOException("The answer of Razorpay is too large");
        }
        return bytes;
    }

    private static void requirePaymentId(String paymentId) {
        if (paymentId == null || !PAYMENT_ID.matcher(paymentId).matches()) {
            throw new IllegalArgumentException("Not a Razorpay payment id");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static long longValue(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isIntegralNumber() && value.canConvertToLong()
                ? value.longValue()
                : -1;
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] all = new byte[first.length + second.length];
        System.arraycopy(first, 0, all, 0, first.length);
        System.arraycopy(second, 0, all, first.length, second.length);
        return all;
    }

    @Override
    public String toString() {
        return "RazorpayClient[hidden]";
    }
}
