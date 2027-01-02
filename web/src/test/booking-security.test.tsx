import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NextRequest } from "next/server";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { settings } from "@elite-cloak-room/config";
import { BookingFlowRoute, StepRoute } from "@/app/book/_flow/flow-route";
import { ConfirmedRoute } from "@/app/book/_steps/confirmation";
import { paymentTiming } from "@/app/book/_steps/pay/pay-context";
import type { CheckoutOptions } from "@/app/book/_steps/pay/razorpay";
import type {
  AddressInput,
  BookingPatch,
  BookingView,
  BookingVisit,
  SavedAddress,
} from "@/lib/api/booking-api";
import { resetClientForTests } from "@/lib/api/client";
import { apiOrigin } from "@/lib/api/config";
import { proxy } from "@/proxy";
import { bookingId, draft, priced, WithSetup } from "./booking-fixtures";
import { fakeApi, json, me, problem, tokens, type RecordedCall } from "./fake-api";
import { availabilityAnswer, hostel, newId } from "./visit-fixtures";
import { pickupWindow } from "./visit-api";

/*
 * Part 3.8: the booking flow of the website attacked from the browser's side. A whole booking, from
 * step 1 to the confirmation, against a fake API that keeps the booking: no request ever carries a
 * price or a status, text the student typed is shown as text, the checkout gets no secret, and only
 * the booking read as CONFIRMED shows the confirmation. Also: no HTML is ever injected anywhere in
 * the code, and the Content Security Policy still allows exactly Razorpay's two origins.
 */

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({}),
  usePathname: () => "/book",
}));

const GET = `GET /api/v1/bookings/${bookingId}`;
const PATCH = `PATCH /api/v1/bookings/${bookingId}`;
const QUOTE = `POST /api/v1/bookings/${bookingId}/quote`;
const PAYMENTS = `POST /api/v1/bookings/${bookingId}/payments`;
const VERIFY = `POST /api/v1/bookings/${bookingId}/payments/verify`;

/** What a student might type to attack the page of the team, or their own. */
const NOTE = `<img src=x onerror="alert(1)"><script>alert(2)</script> & "quotes"`;
const HOSTEL = "<b>BH-6</b>";
const ROOM = "<i>218</i>";

const startsWith = (text: string) =>
  new RegExp(`^${text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}`);

/** Keys that would let the browser set an amount, a status or an owner. None may ever be sent. */
const FORBIDDEN_KEY =
  /paise|price|total|amount|discount|subtotal|^status$|^userId$|^reference$|confirmed|^currency$|^items$/i;

function forbiddenKeysIn(body: unknown): string[] {
  const found: string[] = [];
  const walk = (value: unknown) => {
    if (typeof value !== "object" || value === null) return;
    for (const [key, inner] of Object.entries(value)) {
      if (FORBIDDEN_KEY.test(key)) found.push(key);
      walk(inner);
    }
  };
  walk(body);
  return found;
}

/** Razorpay's checkout, as the page uses it. */
class FakeRazorpay {
  static instances: FakeRazorpay[] = [];
  constructor(readonly options: CheckoutOptions) {
    FakeRazorpay.instances.push(this);
  }
  on() {}
  open() {}
  static get last(): FakeRazorpay {
    const instance = FakeRazorpay.instances.at(-1);
    if (!instance) throw new Error("The checkout was never opened");
    return instance;
  }
}

const addDaysTo = (date: string, days: number) =>
  new Date(Date.parse(`${date}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10);

function visitOf(
  kind: BookingVisit["kind"],
  choice: { date: string; slotId: string; addressId: string },
  addresses: SavedAddress[],
): BookingVisit {
  const slot = settings.visits.timeSlots.find(({ id }) => id === choice.slotId)!;
  const { id, kind: addressKind, locationId, ...lines } = addresses.find(
    ({ id: candidate }) => candidate === choice.addressId,
  )!;
  return {
    kind,
    date: choice.date,
    slotId: slot.id,
    start: slot.start,
    end: slot.end,
    status: "SCHEDULED",
    addressId: id,
    address: {
      kind: addressKind,
      locationId,
      hostel: lines.hostel,
      room: lines.room,
      house: lines.house,
      street: lines.street,
      landmark: lines.landmark,
      city: lines.city,
      state: lines.state,
      pinCode: lines.pinCode,
    },
  };
}

/** A booking API that keeps one booking and applies every change like the backend. */
function bookingBackend(start: BookingView) {
  let stored = start;
  let addresses: SavedAddress[] = [];
  const includedDays = settings.storage.includedDays;
  const api = fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [GET]: () => json(200, stored),
    "GET /api/v1/addresses": () => json(200, { addresses }),
    "POST /api/v1/addresses": ({ body }) => {
      const input = body as AddressInput;
      const created = {
        ...hostel,
        ...input,
        landmark: input.landmark ?? null,
        id: newId,
        label: null,
        isDefault: true,
      } as SavedAddress;
      addresses = [created];
      return json(201, created);
    },
    "GET /api/v1/availability": ({ query }) => {
      const pickupDate = query.get("pickupDate");
      const window =
        query.get("kind") === "RETURN" && pickupDate
          ? {
              today: pickupWindow.today,
              firstDate: addDaysTo(pickupDate, 1),
              lastDate: addDaysTo(pickupDate, includedDays - 1 + settings.storage.maxExtraWeeks * 7),
            }
          : pickupWindow;
      return json(200, availabilityAnswer(query, window));
    },
    [PATCH]: ({ body }) => {
      const { version, ...patch } = body as BookingPatch & { version: number };
      if (version !== stored.version) return problem(409, { reason: "booking-changed" });
      const next: BookingView = {
        ...stored,
        version: stored.version + 1,
        // Any change of a priced booking moves it back to DRAFT.
        status: "DRAFT",
        priceLines: [],
        totalPaise: null,
        subtotalPaise: null,
        discountPaise: null,
      };
      if (patch.draftStep) next.draftStep = patch.draftStep;
      if (patch.addOns) next.addOns = patch.addOns;
      if (patch.customerNote !== undefined) next.customerNote = patch.customerNote || null;
      if (patch.packing !== undefined) next.packing = patch.packing;
      if (patch.pickup) {
        next.pickup = visitOf("PICKUP", patch.pickup, addresses);
        next.includedUntil = addDaysTo(patch.pickup.date, includedDays - 1);
      }
      if (patch.return) {
        if ("decideLater" in patch.return) {
          next.return = null;
          next.extraWeeks = patch.return.extraWeeks ?? 0;
        } else {
          next.return = visitOf("RETURN", patch.return, addresses);
        }
      }
      stored = next;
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
        quoteExpiresAt: new Date(Date.now() + 30 * 60_000).toISOString(),
      };
      return json(200, stored);
    },
    [PAYMENTS]: () =>
      json(200, {
        keyId: "rzp_test_FAKEKEY",
        orderId: "order_FAKE1",
        amountPaise: 85700,
        currency: "INR",
        bookingReference: "ECR-7K3M9QXD",
        prefill: { name: "Rahul Sharma" },
      }),
    // A lie (or a replay): only the booking read from the API may confirm.
    [VERIFY]: () => json(200, { status: "confirmed" }),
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

function renderStep(step: string) {
  return render(
    <WithSetup>
      <BookingFlowRoute bookingId={bookingId}>
        <StepRoute step={step} />
      </BookingFlowRoute>
    </WithSetup>,
  );
}

/** The step the page asked the router to open last. */
async function expectNavigationTo(step: number | "confirmed") {
  await waitFor(
    () =>
      expect([...router.push.mock.calls, ...router.replace.mock.calls].flat()).toContain(
        `/book/${bookingId}/${step}`,
      ),
    { timeout: 3000 },
  );
}

/** No element made from what the student typed: the payloads are only text. */
function expectNoInjectedElements(container: HTMLElement) {
  expect(container.querySelector('img[src="x"]')).toBeNull();
  expect(container.querySelector("script")).toBeNull();
  expect(container.querySelector("[onerror]")).toBeNull();
  for (const element of container.querySelectorAll("b, i")) {
    expect(element.textContent).not.toMatch(/BH-6|218/);
  }
}

const originalTiming = { ...paymentTiming };

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  router.push.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  // Only the clock: "today" in India is 10 May 2027, as the fake API says.
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2027-05-10T04:30:00Z"));
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    this.removeAttribute("open");
  };
  FakeRazorpay.instances = [];
  vi.stubGlobal("Razorpay", FakeRazorpay);
  paymentTiming.pollDelaysMs = [5];
  paymentTiming.maxWaitMs = 60_000;
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  Object.assign(paymentTiming, originalTiming);
});

test(
  "a whole booking sends choices only, shows typed text as text and confirms only what the API reads as CONFIRMED",
  { timeout: 30_000 },
  async () => {
    const user = userEvent.setup();
    const api = bookingBackend(draft());

    // Step 1: the plan.
    let view = renderStep("1");
    await user.click(await screen.findByRole("button", { name: "Continue" }));
    await expectNavigationTo(2);
    view.unmount();

    // Step 2: an add-on and a note with HTML in it.
    view = renderStep("2");
    await user.click(await screen.findByRole("button", { name: "Add one: Cycle" }));
    await user.type(screen.getByLabelText("Note for our team (optional)"), NOTE);
    await user.tab();
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await expectNavigationTo(3);
    expect(api.stored.customerNote).toBe(NOTE);
    expect(api.stored.addOns).toEqual({ cycle: 1 });
    view.unmount();

    // Step 3: a new hostel address with HTML in it, a date and a slot.
    view = renderStep("3");
    await user.click(await screen.findByRole("button", { name: "Add a new address" }));
    const dialog = await screen.findByRole("dialog", { name: "Add a new address" });
    await user.type(within(dialog).getByRole("textbox", { name: "Hostel / block" }), HOSTEL);
    await user.type(within(dialog).getByRole("textbox", { name: "Room number" }), ROOM);
    await user.click(within(dialog).getByRole("button", { name: "Save address" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(screen.getByRole("radio", { name: startsWith(`${HOSTEL}, Room ${ROOM}`) })).toBeChecked();
    await user.click(await screen.findByRole("button", { name: /^Saturday, 15 May 2027/ }));
    const slots = screen.getByRole("region", { name: "Time slot" });
    await user.click(within(slots).getByRole("button", { name: "11 AM – 1 PM Available" }));
    await waitFor(() => expect(api.stored.pickup?.slotId).toBe("midday"));
    expectNoInjectedElements(view.container);
    const toStep4 = screen.getByRole("button", { name: "Continue" });
    await waitFor(() => expect(toStep4).toBeEnabled());
    await user.click(toStep4);
    await expectNavigationTo(4);
    view.unmount();

    // Step 4: decide later, with two extra weeks.
    view = renderStep("4");
    const weeks = await screen.findByRole("group", { name: "Extra weeks" });
    await user.click(within(weeks).getByRole("button", { name: "Add one: Extra weeks" }));
    await user.click(within(weeks).getByRole("button", { name: "Add one: Extra weeks" }));
    await user.click(screen.getByRole("button", { name: "Continue to review" }));
    await expectNavigationTo(5);
    expect(api.stored.extraWeeks).toBe(2);
    view.unmount();

    // Step 5: priced by the API, the typed text shown as text, then Pay.
    view = renderStep("5");
    await waitFor(() => expect(api.callsTo(QUOTE)).toHaveLength(1));
    const details = await screen.findByRole("region", { name: "Your booking details" });
    expect(within(details).getByText(NOTE)).toBeInTheDocument();
    expect(within(details).getByText(startsWith(`${HOSTEL}, Room ${ROOM}`))).toBeInTheDocument();
    expectNoInjectedElements(view.container);
    await user.click(await screen.findByRole("checkbox", { name: /I agree to the/ }));
    await user.click(await screen.findByRole("button", { name: /^Pay ₹/ }));
    await waitFor(() => expect(FakeRazorpay.instances).toHaveLength(1));

    // The checkout gets the key id, the server's order and amount, and no secret.
    const { options } = FakeRazorpay.last;
    expect(Object.keys(options).sort()).toEqual(
      ["amount", "currency", "description", "handler", "key", "modal", "name", "order_id", "prefill", "theme"].sort(),
    );
    expect(options.key).toMatch(/^rzp_test_/);
    expect(options.amount).toBe(85700);
    expect(JSON.stringify(options)).not.toMatch(/secret|signature|webhook/i);

    // The checkout's answer, and verify says "confirmed": still nothing is confirmed.
    act(() =>
      options.handler({
        razorpay_order_id: "order_FAKE1",
        razorpay_payment_id: "pay_FAKE1",
        razorpay_signature: "f".repeat(64),
      }),
    );
    await waitFor(() => expect(api.callsTo(VERIFY)).toHaveLength(1));
    const reads = api.callsTo(GET).length;
    await waitFor(() => expect(api.callsTo(GET).length).toBeGreaterThan(reads + 3));
    expect(screen.getByRole("heading", { name: "Confirming your payment…" })).toBeInTheDocument();
    expect(router.replace).not.toHaveBeenCalledWith(`/book/${bookingId}/confirmed`);
    expect(router.push).not.toHaveBeenCalledWith(`/book/${bookingId}/confirmed`);

    // The webhook has confirmed it: the booking read from the API says so.
    api.stored = {
      ...api.stored,
      status: "CONFIRMED",
      version: api.stored.version + 1,
      confirmedAt: new Date().toISOString(),
      payment: {
        status: "CAPTURED",
        method: "UPI",
        amountPaise: 85700,
        refundedPaise: 0,
        capturedAt: new Date().toISOString(),
      },
    };
    await expectNavigationTo("confirmed");
    view.unmount();

    // C6 shows the address as text too.
    view = render(
      <WithSetup>
        <BookingFlowRoute bookingId={bookingId}>
          <ConfirmedRoute />
        </BookingFlowRoute>
      </WithSetup>,
    );
    expect(await screen.findByText(/ECR-7K3M9QXD/)).toBeInTheDocument();
    expect(view.container.textContent).toContain(HOSTEL);
    expectNoInjectedElements(view.container);

    // Every request of the whole flow: choices only.
    const sent: RecordedCall[] = api.calls.filter((call) => call.body !== undefined);
    expect(sent.length).toBeGreaterThan(8);
    const offending = sent.flatMap((call) =>
      forbiddenKeysIn(call.body).map((key) => `${call.method} ${call.path}: ${key}`),
    );
    expect(offending).toEqual([]);
    expect(api.callsTo(PAYMENTS).every((call) => call.body === undefined)).toBe(true);
    // The steps the flow went through all reached the API.
    for (const endpoint of [PATCH, QUOTE, PAYMENTS, VERIFY, "POST /api/v1/addresses"]) {
      expect(api.callsTo(endpoint).length, endpoint).toBeGreaterThan(0);
    }
  },
);

// ---- The code ----

const SOURCE = join(__dirname, "..");

function allFiles(folder: string): string[] {
  return readdirSync(folder).flatMap((name) => {
    const path = join(folder, name);
    if (statSync(path).isDirectory()) return allFiles(path);
    return /\.(ts|tsx|js|jsx|mjs)$/.test(name) ? [path] : [];
  });
}

test("no file in web/src injects HTML, not even a test", () => {
  const self = relative(SOURCE, __filename);
  const found: string[] = [];
  for (const file of allFiles(SOURCE)) {
    const name = relative(SOURCE, file);
    // This file and the check of part 2.9 name what they look for.
    if (name === self || name === join("test", "content-security.test.ts")) continue;
    const text = readFileSync(file, "utf8");
    for (const [what, pattern] of [
      ["dangerouslySetInnerHTML", /dangerouslySetInnerHTML/],
      // Clearing with "" is allowed; writing any other text is not.
      ["writing innerHTML or outerHTML", /\.(inner|outer)HTML\s*\+?=\s*(?![\s=]|""|'')/],
      ["insertAdjacentHTML", /insertAdjacentHTML/],
      ["createContextualFragment", /createContextualFragment/],
      ["srcdoc", /srcdoc/i],
    ] as const) {
      if (pattern.test(text)) found.push(`${name}: ${what}`);
    }
  }
  expect(found).toEqual([]);
});

test("the policy keeps the nonce and 'strict-dynamic', with exactly Razorpay's two origins", () => {
  const response = proxy(new NextRequest("http://localhost:3000/book"));
  const policy = response.headers.get("content-security-policy") ?? "";
  const directives = new Map(
    policy
      .split(";")
      .map((part) => part.trim().split(/\s+/))
      .filter((words) => words[0])
      .map(([name, ...values]) => [name!, values]),
  );
  const scripts = directives.get("script-src") ?? [];
  expect(scripts).toContain("'strict-dynamic'");
  expect(scripts.some((value) => /^'nonce-[A-Za-z0-9+/]{22}=='$/.test(value))).toBe(true);
  expect(scripts).not.toContain("'unsafe-inline'");
  expect(scripts).not.toContain("'unsafe-eval'");

  // Every origin outside the website, directive by directive.
  const outside = [...directives].flatMap(([name, values]) =>
    values.filter((value) => /^https?:\/\//.test(value)).map((value) => `${name} ${value}`),
  );
  expect(outside.filter((entry) => !entry.startsWith("connect-src ")).sort()).toEqual(
    [
      "frame-src https://api.razorpay.com",
      "frame-src https://checkout.razorpay.com",
      "script-src https://checkout.razorpay.com",
    ].sort(),
  );
  // connect-src: the API only (lib/api/config), never Razorpay.
  expect(outside.filter((entry) => entry.startsWith("connect-src "))).toEqual([
    `connect-src ${new URL(apiOrigin).origin}`,
  ]);
  expect(policy).not.toMatch(/razorpay\.com\/\*|\*\.razorpay|https:\s|https:;/);
});
