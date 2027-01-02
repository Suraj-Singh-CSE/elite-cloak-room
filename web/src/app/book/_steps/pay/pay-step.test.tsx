import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import type { BookingView, CheckoutResult } from "@/lib/api/booking-api";
import { resetClientForTests } from "@/lib/api/client";
import { bookingId, priceKeysIn, priced, WithSetup } from "@/test/booking-fixtures";
import { fakeApi, json, problem, tokens, type Handler } from "@/test/fake-api";
import { BookingFlowProvider } from "../../_flow/booking-flow-provider";
import { StepRoute } from "../../_flow/flow-route";
import type { StepRegistry } from "../../_flow/steps";
import { bookingSteps } from "..";
import { paymentTiming } from "./pay-context";
import type { CheckoutFailure, CheckoutOptions } from "./razorpay";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({}),
  usePathname: () => "/book",
}));

const REFRESH = "POST /api/v1/auth/refresh";
const GET = `GET /api/v1/bookings/${bookingId}`;
const PATCH = `PATCH /api/v1/bookings/${bookingId}`;
const QUOTE = `POST /api/v1/bookings/${bookingId}/quote`;
const PAYMENTS = `POST /api/v1/bookings/${bookingId}/payments`;
const VERIFY = `POST /api/v1/bookings/${bookingId}/payments/verify`;

const inMinutes = (minutes: number) => new Date(Date.now() + minutes * 60_000).toISOString();

/** What POST …/payments answers: the amount is the server's, not the booking's shown total. */
const paymentStart = {
  keyId: "rzp_test_FAKEKEY",
  orderId: "order_FAKE1",
  amountPaise: 85700,
  currency: "INR",
  bookingReference: "ECR-7K3M9QXD",
  prefill: { name: "Rahul Sharma" },
};

const checkoutAnswer: CheckoutResult = {
  razorpay_order_id: "order_FAKE1",
  razorpay_payment_id: "pay_FAKE1",
  razorpay_signature: "f".repeat(64),
};

/** Razorpay's checkout, as the page uses it: records its options and lets a test play the student. */
class FakeRazorpay {
  static instances: FakeRazorpay[] = [];
  readonly listeners: Record<string, (response: CheckoutFailure) => void> = {};
  opened = 0;
  constructor(readonly options: CheckoutOptions) {
    FakeRazorpay.instances.push(this);
  }
  on(event: string, listener: (response: CheckoutFailure) => void) {
    this.listeners[event] = listener;
  }
  open() {
    this.opened += 1;
  }
  static get last(): FakeRazorpay {
    const instance = FakeRazorpay.instances.at(-1);
    if (!instance) throw new Error("The checkout was never opened");
    return instance;
  }
}

/** A booking API that keeps the booking; `then` lets a test change what GET answers next. */
function payApi(start: BookingView, overrides: Record<string, Handler> = {}) {
  let stored = start;
  const api = fakeApi({
    [REFRESH]: () => tokens("access-1"),
    [GET]: () => json(200, stored),
    [PATCH]: ({ body }) => {
      const { version, ...patch } = body as { version: number } & Partial<BookingView>;
      if (version !== stored.version) return problem(409, { reason: "booking-changed" });
      // Any change of a priced booking moves it back to DRAFT (backend/README.md).
      stored = {
        ...stored,
        ...patch,
        status: "DRAFT",
        priceLines: [],
        totalPaise: null,
        version: stored.version + 1,
      };
      return json(200, stored);
    },
    [QUOTE]: ({ body }) => {
      const { version } = body as { version: number };
      if (version !== stored.version) return problem(409, { reason: "booking-changed" });
      const { priceLines, subtotalPaise, discountPaise, totalPaise } = priced();
      stored = {
        ...stored,
        status: "AWAITING_PAYMENT",
        version: stored.version + 1,
        priceLines,
        subtotalPaise,
        discountPaise,
        totalPaise,
        quoteExpiresAt: inMinutes(30),
      };
      return json(200, stored);
    },
    [PAYMENTS]: () => json(200, paymentStart),
    [VERIFY]: () => json(200, { status: "processing" }),
    ...overrides,
  });
  return {
    ...api,
    get stored() {
      return stored;
    },
    set stored(value: BookingView) {
      stored = value;
    },
  };
}

/** Every step built, so Edit and the links back can be tried (3.6 builds steps 3 and 4). */
const allBuilt: StepRegistry = {
  ...bookingSteps,
  steps: bookingSteps.steps.map((definition) => ({ ...definition, built: true })),
};

function renderPay(registry: StepRegistry = bookingSteps) {
  return render(
    <WithSetup>
      <BookingFlowProvider bookingId={bookingId} registry={registry}>
        <StepRoute step="5" />
      </BookingFlowProvider>
    </WithSetup>,
  );
}

const payButton = () => screen.findByRole("button", { name: /^Pay ₹/ });
const priceCard = () => screen.getByRole("region", { name: "Price details" });

async function tickTermsAndPay(user: ReturnType<typeof userEvent.setup>) {
  await user.click(await screen.findByRole("checkbox", { name: /I agree to the/ }));
  await user.click(await payButton());
}

const originalTiming = { ...paymentTiming };

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  router.push.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  // jsdom does not have the methods of <dialog>.
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    this.removeAttribute("open");
  };
  FakeRazorpay.instances = [];
  vi.stubGlobal("Razorpay", FakeRazorpay);
  paymentTiming.pollDelaysMs = [5];
  paymentTiming.maxWaitMs = 300;
});

afterEach(() => {
  vi.unstubAllGlobals();
  Object.assign(paymentTiming, originalTiming);
});

// ---- The price ----

test("a draft is priced on arrival with its version; the card shows the server's lines only", async () => {
  const api = payApi(
    priced({ status: "DRAFT", version: 3, priceLines: [], totalPaise: null, quoteExpiresAt: null }),
  );
  renderPay(allBuilt);
  expect(
    await screen.findByRole("heading", { level: 1, name: "Review & pay" }),
  ).toBeInTheDocument();
  await waitFor(() => expect(api.callsTo(QUOTE)).toHaveLength(1));
  expect(api.callsTo(QUOTE)[0]?.body).toEqual({ version: 3 });
  expect(priceKeysIn(api.callsTo(QUOTE)[0]?.body)).toEqual([]);

  const card = await screen.findByRole("region", { name: "Price details" });
  await within(card).findByText("Basic Plan · 60 days");
  expect(within(card).getByText("Cycle × 1")).toBeInTheDocument();
  expect(within(card).getByText("Pick-up & drop-off · Free")).toBeInTheDocument();
  expect(within(card).getByText("Free")).toBeInTheDocument();
  // 85700 is the server's total; the lines add up to 85800, so a sum in the browser would show.
  expect(within(card).getByText("₹857")).toBeInTheDocument();
  expect(within(card).queryByText("₹858")).not.toBeInTheDocument();
  expect(await payButton()).toHaveTextContent("Pay ₹857");
  expect(screen.queryByText("Estimated total")).not.toBeInTheDocument();
  // Priced once only, also when the answer comes back.
  expect(api.callsTo(QUOTE)).toHaveLength(1);
});

test("the review lists the booking's details and the Booking ID fits", async () => {
  payApi(priced({ quoteExpiresAt: inMinutes(30), customerNote: "Mattress is double-size" }));
  renderPay(allBuilt);
  const details = await screen.findByRole("region", { name: "Your booking details" });
  expect(within(details).getByText("Basic Plan · 60 days")).toBeInTheDocument();
  expect(within(details).getByText(/^Mattress, 2 pillows.* \+ Cycle × 1$/)).toBeInTheDocument();
  expect(
    within(details).getByText(/^BH-4, Room 512.* · Sat 15 May · 11 AM – 1 PM$/),
  ).toBeInTheDocument();
  expect(
    within(details).getByText(/^60 days \(15 May – 13 Jul\) · Drop-off: decide later$/),
  ).toBeInTheDocument();
  expect(within(details).getByText("Mattress is double-size")).toBeInTheDocument();
  expect(within(details).getAllByRole("button", { name: /^Edit / })).toHaveLength(5);
  expect(within(details).getByText(/Changing something in a step releases this price/)).toBeInTheDocument();
});

test.each([
  ["PICKUP", "slot-full", 3],
  ["RETURN", "slot-full", 4],
  ["PICKUP", "slot-too-soon", 3],
] as const)(
  "a %s %s while pricing is explained and leads back to step %s",
  async (visit, reason, step) => {
    const user = userEvent.setup();
    const api = payApi(priced({ status: "DRAFT", priceLines: [], totalPaise: null }), {
      [QUOTE]: () => problem(409, { reason, visit }),
    });
    renderPay(allBuilt);
    expect(
      await screen.findByRole("heading", { name: "We couldn't work out your price" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("alert")).toHaveTextContent(/slot|date/i);
    await user.click(screen.getByRole("button", { name: "Choose another time slot" }));
    await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/${step}`));
    expect(api.callsTo(PATCH).at(-1)?.body).toMatchObject({ draftStep: step });
    expect(screen.queryByRole("button", { name: /^Pay ₹/ })).not.toBeInTheDocument();
  },
);

test("pickup-required while pricing leads to step 3", async () => {
  const user = userEvent.setup();
  // The pick-up was removed elsewhere since the booking was loaded.
  payApi(priced({ status: "DRAFT", priceLines: [], totalPaise: null }), {
    [QUOTE]: () => problem(409, { reason: "pickup-required" }),
  });
  renderPay(allBuilt);
  await user.click(await screen.findByRole("button", { name: "Choose your pick-up" }));
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/3`));
});

test("booking-changed while pricing loads the booking and prices the new version", async () => {
  let first = true;
  const api = payApi(priced({ status: "DRAFT", version: 2, priceLines: [], totalPaise: null }), {
    [QUOTE]: () => {
      if (first) {
        // Changed in another tab meanwhile.
        first = false;
        api.stored = { ...api.stored, version: 7 };
        return problem(409, { reason: "booking-changed" });
      }
      api.stored = priced({ version: 8, quoteExpiresAt: inMinutes(30) });
      return json(200, api.stored);
    },
  });
  renderPay(allBuilt);
  expect(await payButton()).toHaveTextContent("Pay ₹857");
  expect(api.callsTo(QUOTE).map((call) => call.body)).toEqual([{ version: 2 }, { version: 7 }]);
});

test("the price is held with a countdown that ticks", async () => {
  payApi(priced({ quoteExpiresAt: new Date(Date.now() + 90_000).toISOString() }));
  renderPay(allBuilt);
  const held = await screen.findByText(/^Price and time slot held for 1:(29|30)$/);
  await waitFor(() => expect(held).toHaveTextContent(/held for 1:(27|28)$/), { timeout: 3000 });
  expect(
    screen.getByText("The price and your time slot are held for 2 more minutes."),
  ).toBeInTheDocument();
});

test("an expired price shows 'This price has expired' and Update price prices it again", async () => {
  const user = userEvent.setup();
  const api = payApi(
    priced({ version: 4, quoteExpiresAt: new Date(Date.now() - 1000).toISOString() }),
  );
  renderPay(allBuilt);
  expect(await screen.findByText("This price has expired")).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /^Pay ₹/ })).not.toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Update price" }));
  expect(await payButton()).toBeEnabled();
  expect(api.callsTo(QUOTE).map((call) => call.body)).toEqual([{ version: 4 }]);
  expect(screen.queryByText("This price has expired")).not.toBeInTheDocument();
});

// ---- Terms and Pay ----

test("Pay needs the terms: without them nothing is started and the box says why", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await user.click(await payButton());
  expect(
    await screen.findByText("Tick the box to agree to the terms before you pay."),
  ).toBeInTheDocument();
  expect(screen.getByRole("checkbox", { name: /I agree to the/ })).toHaveFocus();
  expect(api.callsTo(PAYMENTS)).toHaveLength(0);
  expect(FakeRazorpay.instances).toHaveLength(0);
  const terms = screen.getByRole("checkbox", { name: /I agree to the/ });
  expect(
    within(terms.closest("div")!.parentElement!).getByRole("link", { name: "Terms of Use" }),
  ).toHaveAttribute("href", "/terms");
  expect(screen.getByRole("link", { name: "Refund & Cancellation" })).toHaveAttribute(
    "href",
    "/refund-policy",
  );
  expect(screen.getByRole("link", { name: "Items we can't store" })).toHaveAttribute(
    "href",
    "/items-we-cant-store",
  );
});

test("Pay opens Razorpay with exactly the server's order, amount and key, and no secret", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    // A different amount than the page shows: the checkout must take the server's answer.
    [PAYMENTS]: () => json(200, { ...paymentStart, amountPaise: 12345 }),
  });
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  expect(api.callsTo(PAYMENTS)).toHaveLength(1);
  expect(api.callsTo(PAYMENTS)[0]?.body).toBeUndefined();
  const { options } = FakeRazorpay.last;
  expect(options).toEqual({
    key: "rzp_test_FAKEKEY",
    order_id: "order_FAKE1",
    amount: 12345,
    currency: "INR",
    name: "Elite Cloak Room",
    description: "Booking ECR-7K3M9QXD",
    prefill: { name: "Rahul Sharma" },
    theme: { color: "#2c2d5b" },
    handler: expect.any(Function),
    modal: { ondismiss: expect.any(Function) },
  });
  expect(JSON.stringify(options)).not.toMatch(/secret/i);
  expect(FakeRazorpay.last.opened).toBe(1);
  expect(FakeRazorpay.last.listeners["payment.failed"]).toEqual(expect.any(Function));
});

test("a double click on Pay starts one payment and opens one checkout", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await user.click(await screen.findByRole("checkbox", { name: /I agree to the/ }));
  await user.dblClick(await payButton());
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  expect(api.callsTo(PAYMENTS)).toHaveLength(1);
});

test("after the checkout: verify, then 'Confirming…' until the API reads CONFIRMED, then C6", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));

  act(() => FakeRazorpay.last.options.handler(checkoutAnswer));
  expect(
    await screen.findByRole("heading", { name: "Confirming your payment…" }),
  ).toBeInTheDocument();
  await waitFor(() => expect(api.callsTo(VERIFY)).toHaveLength(1));
  expect(api.callsTo(VERIFY)[0]?.body).toEqual(checkoutAnswer);
  expect(priceKeysIn(api.callsTo(VERIFY)[0]?.body)).toEqual([]);

  // The webhook has not arrived: the booking is read again and again, and nothing is confirmed.
  await waitFor(() => expect(api.callsTo(GET).length).toBeGreaterThan(3));
  expect(router.replace).not.toHaveBeenCalledWith(`/book/${bookingId}/confirmed`);

  api.stored = priced({
    status: "CONFIRMED",
    version: 3,
    payment: {
      status: "CAPTURED",
      method: "UPI",
      amountPaise: 85700,
      refundedPaise: 0,
      capturedAt: inMinutes(0),
    },
  });
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/confirmed`));
});

test("verify's 'confirmed' alone shows no confirmation: only the booking read as CONFIRMED does", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    [VERIFY]: () => json(200, { status: "confirmed" }),
  });
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  act(() => FakeRazorpay.last.options.handler(checkoutAnswer));
  await waitFor(() => expect(api.callsTo(VERIFY)).toHaveLength(1));
  await waitFor(() => expect(api.callsTo(GET).length).toBeGreaterThan(3));
  expect(screen.getByRole("heading", { name: "Confirming your payment…" })).toBeInTheDocument();
  expect(router.replace).not.toHaveBeenCalledWith(`/book/${bookingId}/confirmed`);
});

test("a failed verify still waits for the webhook, which alone decides", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    [VERIFY]: () => problem(400, { reason: "payment-not-verified" }),
  });
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  act(() => FakeRazorpay.last.options.handler(checkoutAnswer));
  await waitFor(() => expect(api.callsTo(VERIFY)).toHaveLength(1));
  expect(
    await screen.findByRole("heading", { name: "Confirming your payment…" }),
  ).toBeInTheDocument();
  api.stored = priced({ status: "CONFIRMED", version: 3 });
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/confirmed`));
});

test("no confirmation within the wait: 'still waiting' with Check again, which reads again", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  act(() => FakeRazorpay.last.options.handler(checkoutAnswer));
  expect(
    await screen.findByRole("heading", { name: "We're still waiting for Razorpay" }),
  ).toBeInTheDocument();
  const reads = api.callsTo(GET).length;
  api.stored = priced({ status: "CONFIRMED", version: 3 });
  await user.click(screen.getByRole("button", { name: "Check again" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/confirmed`));
  expect(api.callsTo(GET).length).toBeGreaterThan(reads);
});

test("closing the checkout shows 'Payment cancelled'; Try again starts the same payment again", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  act(() => FakeRazorpay.last.options.modal.ondismiss());
  const dialog = await screen.findByRole("dialog", { name: "Payment cancelled" });
  expect(within(dialog).getByText(/Nothing was charged/)).toBeInTheDocument();
  await user.click(within(dialog).getByRole("button", { name: "Try again" }));
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(2));
  // The API gives back the same open order (backend/README.md, Payments).
  expect(api.callsTo(PAYMENTS)).toHaveLength(2);
  expect(FakeRazorpay.last.options.order_id).toBe("order_FAKE1");
  expect(api.callsTo(VERIFY)).toHaveLength(0);
});

test("payment.failed then closing: 'didn't go through' with a category, never Razorpay's text", async () => {
  const user = userEvent.setup();
  payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await tickTermsAndPay(user);
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
  act(() => {
    FakeRazorpay.last.listeners["payment.failed"]?.({
      error: {
        code: "BAD_REQUEST_ERROR",
        description: "RAW PROVIDER TEXT card 4111",
        source: "bank",
        step: "payment_authorization",
        reason: "payment_declined",
      },
    });
  });
  // Razorpay's own window stays open for another try: nothing covers it yet.
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  act(() => FakeRazorpay.last.options.modal.ondismiss());
  const dialog = await screen.findByRole("dialog", { name: "Payment didn't go through" });
  expect(within(dialog).getByText("Your bank or card declined the payment.")).toBeInTheDocument();
  expect(document.body).not.toHaveTextContent("RAW PROVIDER TEXT");
  expect(within(dialog).getByRole("button", { name: "Try again" })).toBeInTheDocument();
  expect(within(dialog).getByRole("button", { name: "Change method" })).toBeInTheDocument();
  await user.click(within(dialog).getByRole("button", { name: "Try again" }));
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(2));
});

test("online payment switched off: a clear card, and Pay stays disabled", async () => {
  const user = userEvent.setup();
  payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    [PAYMENTS]: () => problem(503, { reason: "payments-unavailable" }),
  });
  renderPay();
  await tickTermsAndPay(user);
  expect(
    await within(priceCard()).findByText("Online payment isn't available yet"),
  ).toBeInTheDocument();
  expect(within(priceCard()).getByRole("button", { name: /^Pay ₹/ })).toBeDisabled();
  expect(FakeRazorpay.instances).toHaveLength(0);
});

test("a payment already on its way: 'Confirming…' and the booking is read until confirmed", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    [PAYMENTS]: () => problem(409, { reason: "payment-in-progress" }),
  });
  renderPay();
  await tickTermsAndPay(user);
  expect(
    await screen.findByRole("heading", { name: "Confirming your payment…" }),
  ).toBeInTheDocument();
  expect(FakeRazorpay.instances).toHaveLength(0);
  api.stored = priced({ status: "CONFIRMED", version: 3 });
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/confirmed`));
});

test("opening step 5 while Razorpay has the payment waits for the webhook at once", async () => {
  const api = payApi(
    priced({
      quoteExpiresAt: inMinutes(30),
      payment: {
        status: "CAPTURED",
        method: "UPI",
        amountPaise: 85700,
        refundedPaise: 0,
        capturedAt: null,
      },
    }),
  );
  renderPay();
  const dialog = await screen.findByRole("dialog", { name: "Confirming your payment…" });
  expect(within(dialog).getByText("₹857 · UPI · Booking ECR-7K3M9QXD")).toBeInTheDocument();
  api.stored = priced({ status: "CONFIRMED", version: 3 });
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/confirmed`));
});

test("quote-expired when paying: the price is shown as expired, to be priced again", async () => {
  const user = userEvent.setup();
  payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    [PAYMENTS]: () => problem(409, { reason: "quote-expired" }),
  });
  renderPay();
  await tickTermsAndPay(user);
  expect(await screen.findByText("This price has expired")).toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Update price" })).toBeInTheDocument();
});

test("Razorpay down or no network: said beside Pay, which can be pressed again", async () => {
  const user = userEvent.setup();
  let calls = 0;
  payApi(priced({ quoteExpiresAt: inMinutes(30) }), {
    [PAYMENTS]: () =>
      ++calls === 1
        ? problem(503, { reason: "payment-provider-unavailable" })
        : json(200, paymentStart),
  });
  renderPay();
  await tickTermsAndPay(user);
  expect(await within(priceCard()).findByRole("alert")).toHaveTextContent(
    "We couldn't start the payment.",
  );
  await user.click(await payButton());
  await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));
});

test("Edit opens the step as it is; the price and places stay until something is changed", async () => {
  const user = userEvent.setup();
  const api = payApi(priced({ version: 6, quoteExpiresAt: inMinutes(30) }));
  renderPay();
  await user.click(await screen.findByRole("button", { name: "Edit Pick-up" }));
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/3`));
  // No change is sent: the API moves the booking back to DRAFT only with the first real change.
  expect(api.callsTo(PATCH)).toHaveLength(0);
  expect(api.callsTo(QUOTE)).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "← Back to storage & return" }));
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/4`));
});

test("every section has Edit; the contact has none (the profile comes in Phase 4)", async () => {
  payApi(priced({ quoteExpiresAt: inMinutes(30) }));
  renderPay();
  const details = await screen.findByRole("region", { name: "Your booking details" });
  for (const name of ["Plan", "Items", "Pick-up", "Storage & return"]) {
    expect(within(details).getByRole("button", { name: `Edit ${name}` })).toBeInTheDocument();
  }
  expect(within(details).queryByRole("button", { name: /Edit Contact/ })).not.toBeInTheDocument();
});
