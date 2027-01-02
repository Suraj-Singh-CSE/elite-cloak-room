package com.elitecloakroom.api.payment;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A local stand-in for the Razorpay API, with the JDK's own HTTP server: the tests never call
 * api.razorpay.com. It answers orders, refunds and payment reads like Razorpay, remembers every
 * request, and can be told to fail or to be slow. Public for {@code BookingAttackScenariosTest}.
 */
public final class FakeRazorpay implements AutoCloseable {

    /** One request as the fake received it. */
    public record Received(
            String method, String path, Map<String, List<String>> headers, String body) {

        public String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name)) {
                    return entry.getValue().getFirst();
                }
            }
            return null;
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final AtomicInteger counter = new AtomicInteger();
    private final AtomicInteger failStatus = new AtomicInteger();
    private final AtomicLong delayMillis = new AtomicLong();
    private final AtomicReference<String> orderAnswer = new AtomicReference<>();
    private final AtomicReference<String> paymentAnswer = new AtomicReference<>();

    public FakeRazorpay() {
        try {
            server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException failed) {
            throw new IllegalStateException(failed);
        }
        server.createContext("/", this::answer);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public List<Received> received() {
        return List.copyOf(received);
    }

    public List<Received> received(String method, String pathStart) {
        return received.stream()
                .filter(request -> request.method().equals(method))
                .filter(request -> request.path().startsWith(pathStart))
                .toList();
    }

    /** Every call answers this status (with a body that must never be logged), until reset. */
    public void failWith(int status) {
        failStatus.set(status);
    }

    public void delay(Duration delay) {
        delayMillis.set(delay.toMillis());
    }

    /** The body of the next order answers instead of a correct one, until reset. */
    void answerOrdersWith(String body) {
        orderAnswer.set(body);
    }

    void answerPaymentsWith(String body) {
        paymentAnswer.set(body);
    }

    public void reset() {
        received.clear();
        failStatus.set(0);
        delayMillis.set(0);
        orderAnswer.set(null);
        paymentAnswer.set(null);
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body =
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            received.add(
                    new Received(method, path, Map.copyOf(exchange.getRequestHeaders()), body));
            long delay = delayMillis.get();
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            if (failStatus.get() != 0) {
                send(
                        exchange,
                        failStatus.get(),
                        "{\"error\":{\"code\":\"SERVER_ERROR\",\"description\":\"leaky-detail"
                                + " contact +919812345678\"}}");
                return;
            }
            int n = counter.incrementAndGet();
            if (method.equals("POST") && path.equals("/v1/orders")) {
                if (orderAnswer.get() != null) {
                    send(exchange, 200, orderAnswer.get());
                    return;
                }
                JsonNode request = JSON.readTree(body);
                send(
                        exchange,
                        200,
                        JSON.writeValueAsString(
                                Map.of(
                                        "id",
                                        "order_Fake" + n,
                                        "entity",
                                        "order",
                                        "amount",
                                        request.get("amount").longValue(),
                                        "currency",
                                        request.get("currency").stringValue(),
                                        "receipt",
                                        request.get("receipt").stringValue(),
                                        "status",
                                        "created")));
            } else if (method.equals("POST")
                    && path.startsWith("/v1/payments/")
                    && path.endsWith("/refund")) {
                JsonNode request = JSON.readTree(body);
                send(
                        exchange,
                        200,
                        JSON.writeValueAsString(
                                Map.of(
                                        "id",
                                        "rfnd_Fake" + n,
                                        "entity",
                                        "refund",
                                        "amount",
                                        request.get("amount").longValue(),
                                        "status",
                                        "processed")));
            } else if (method.equals("GET") && path.startsWith("/v1/payments/")) {
                if (paymentAnswer.get() != null) {
                    send(exchange, 200, paymentAnswer.get());
                    return;
                }
                send(exchange, 404, "{\"error\":{\"code\":\"BAD_REQUEST_ERROR\"}}");
            } else {
                send(exchange, 404, "{}");
            }
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
