# Payments with Razorpay (test mode)

Part 3.4. The backend takes payments with Razorpay's Standard Checkout, in **test mode only**:
the API refuses a live key (`rzp_live_...`) unless `app.payments.allow-live-keys=true`, which stays
`false` in Phase 3. How it works in the code: [backend/README.md](../backend/README.md#payments).
The security rules: [security](security.md#payments-today).

## How a booking is paid

```mermaid
sequenceDiagram
    participant S as Student's browser
    participant A as API
    participant R as Razorpay
    S->>A: price the booking (part 3.1/3.3): AWAITING_PAYMENT, total_paise, price valid 30 min
    S->>A: POST /api/v1/bookings/{id}/payments
    A->>R: POST /v1/orders (amount = total_paise of the booking)
    R-->>A: order_...
    A-->>S: keyId, orderId, amountPaise, bookingReference, prefill
    S->>R: Checkout (the student pays)
    R-->>S: razorpay_payment_id, razorpay_order_id, razorpay_signature
    S->>A: POST /api/v1/bookings/{id}/payments/verify (for the screen only)
    A-->>S: {status: "processing"} (never confirms)
    R->>A: webhook payment.captured / order.paid (signed)
    A->>A: check signature, record event, lock payment and booking, check amounts
    A-->>R: 200
    Note over A: booking CONFIRMED, or a full refund if it expired, was cancelled,<br/>was priced again, was paid already or the amount differs
    S->>A: reads the booking (part 3.3): CONFIRMED
```

Only the webhook confirms a booking. What the browser sends after the checkout is only used to
show "Processing your payment…" sooner; it cannot confirm anything, because a browser can send
whatever it likes.

## Set up the Razorpay Dashboard (test mode)

You need a Razorpay account. Nothing here takes real money: test mode uses test cards and test UPI
ids from Razorpay's documentation. The names of the menus are those of the Dashboard at the time of
writing; Razorpay moves them from time to time.

1. **Switch to Test Mode** with the toggle at the top of the Dashboard. Everything below must be
   done in test mode; test and live keys, webhooks and payments are separate.
2. **Make the test keys:** Account & Settings → API Keys → Generate Test Key. Copy the key id
   (`rzp_test_...`) and the key secret. The secret is shown once; keep it in a password manager.
3. **Check that payments are captured automatically:** Account & Settings → Payment Capture (or
   Capture Settings) → Automatic capture, with a short expiry. The API never captures by itself; a
   payment that stays authorised is refunded by Razorpay after a few days and the booking stays
   unconfirmed. See [decisions](decisions.md).
4. **Add the webhook:** Account & Settings → Webhooks → Add New Webhook.
   - **Webhook URL:** `https://<address of the API>/api/v1/payments/razorpay/webhook`. Razorpay
     needs an address it can reach over the internet; `localhost` does not work. On your own
     computer use a tunnel (for example Cloudflare Tunnel) to port 8080, and remove the webhook
     when you are done.
   - **Secret:** a new random value, `openssl rand -hex 32`. This is `RAZORPAY_WEBHOOK_SECRET`. It
     is not the key secret.
   - **Active events:** `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`
     and `refund.processed`. Other events are answered and ignored.
   - An alert email for failing webhooks.
5. **Refunds:** nothing to switch on. The API asks for normal refunds (5–7 working days) with an
   idempotency key.

## Run the backend with test keys

The keys come only from the environment, never from a file of the repository, not even
`application-dev.yaml` or a committed `.env`. On Linux and macOS:

```sh
export RAZORPAY_KEY_ID=rzp_test_...          # from step 2
export RAZORPAY_KEY_SECRET=...               # from step 2
export RAZORPAY_WEBHOOK_SECRET=...           # from step 4
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

In PowerShell use `$env:RAZORPAY_KEY_ID = "rzp_test_..."` and so on.

`features.onlinePayment` is `false` in `packages/config/settings.json`, so the payment addresses
answer 503 `payments-unavailable`. To try payments on your own computer, set it to `true` in your
copy and do not commit it: `npm run check:config` refuses it until `cancellation` and `tax` are
confirmed by the client. With it on, the API does not start unless all three variables are set.

| Variable                  | Needed                                                     | Meaning                                                                                                                   |
| ------------------------- | ---------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| `RAZORPAY_KEY_ID`         | with online payment on                                     | The test key id, `rzp_test_...`. Sent to the checkout, so not secret, but set like the others. A live key stops the start |
| `RAZORPAY_KEY_SECRET`     | with online payment on                                     | The secret of the key: Basic auth to the API and the checkout signature                                                   |
| `RAZORPAY_WEBHOOK_SECRET` | with online payment on; without it the webhook answers 503 | The secret of the webhook, at least 16 characters                                                                         |

## Try a payment by hand

1. Price a booking so that it waits for payment: save an address (`POST /api/v1/addresses`), make a
   draft (`POST /api/v1/bookings`), choose the pick-up (`PATCH /api/v1/bookings/{id}`) and price it
   (`POST /api/v1/bookings/{id}/quote`); see
   [Bookings API](../backend/README.md#bookings-api-part-33).
2. `POST /api/v1/bookings/{id}/payments` with the access token. Open the checkout with its answer
   (the website does this from part 3.7) and pay with a test card or the test UPI id `success@razorpay`.
3. Watch the log: `Razorpay webhook handled. type=payment.captured outcome=PROCESSED` and
   `Booking confirmed by webhook`.
4. Dashboard → Webhooks shows every delivery and its answer; a 5xx is sent again by Razorpay.

## Going live (not in Phase 3)

Live keys need the business documents approved by Razorpay, a new webhook in live mode with its own
secret, `app.payments.allow-live-keys=true` on the server only, and a payment with a test key against the
deployed API first (the security check of part 3.8 used the fake Razorpay only; see
[Known limits after Phase 3](security.md#known-limits-after-phase-3)).
