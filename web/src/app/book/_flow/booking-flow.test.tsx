import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { settings } from "@elite-cloak-room/config";
import { AuthProvider } from "@/components/auth/auth-provider";
import { RequireAuth } from "@/components/auth/require-auth";
import type { BookingView } from "@/lib/api/booking-api";
import { resetClientForTests } from "@/lib/api/client";
import {
  bookingId,
  draft,
  otherBookingId,
  priceKeysIn,
  priced,
  testConfig,
  WithSetup,
} from "@/test/booking-fixtures";
import { fakeApi, json, me, problem, tokens, type Handler } from "@/test/fake-api";
import type { BookingConfig } from "./config";
import { BookingEntry } from "./booking-entry";
import { saveDelayMs } from "../_steps/items-step";
import { BookingFlowRoute, StepRoute } from "./flow-route";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({}),
  usePathname: () => "/book",
}));

const REFRESH = "POST /api/v1/auth/refresh";
const CREATE = "POST /api/v1/bookings";
const GET = `GET /api/v1/bookings/${bookingId}`;
const PATCH = `PATCH /api/v1/bookings/${bookingId}`;
const CANCEL = `POST /api/v1/bookings/${bookingId}/cancel`;

/** A fake booking API: PATCH applies the choices to the stored booking and adds 1 to its version. */
function bookingApi(start: BookingView, overrides: Record<string, Handler> = {}) {
  let stored = start;
  const api = fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [GET]: () => json(200, stored),
    [PATCH]: ({ body }) => {
      const { version, ...patch } = body as { version: number } & Partial<BookingView> & {
        customerNote?: string;
      };
      if (version !== stored.version) return problem(409, { reason: "booking-changed" });
      stored = { ...stored, ...patch, version: stored.version + 1 };
      return json(200, stored);
    },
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

function renderStep(step: string, config: BookingConfig = testConfig()) {
  return render(
    <WithSetup config={config}>
      <BookingFlowRoute bookingId={bookingId}>
        <StepRoute step={step} />
      </BookingFlowRoute>
    </WithSetup>,
  );
}

function renderEntry() {
  return render(
    <WithSetup>
      <AuthProvider>
        <RequireAuth>
          <BookingEntry />
        </RequireAuth>
      </AuthProvider>
    </WithSetup>,
  );
}

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  router.push.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  window.history.replaceState(null, "", "/book");
});

afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

// ---- /book ----

test("a visitor of /book is sent to the login with next=/book", async () => {
  fakeApi({ [REFRESH]: () => problem(401) });
  renderEntry();
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login?next=/book"));
});

test("/book asks for the newest draft, or a new one, and opens it at its step", async () => {
  const api = fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [CREATE]: () => json(201, draft()),
  });
  renderEntry();
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/1`));
  expect(api.callsTo(CREATE)).toHaveLength(1);
  expect(api.callsTo(CREATE)[0]?.body).toEqual({
    plan: "BASIC",
    locationId: settings.locations.find((l) => l.status === "live")?.id,
    resumeDraft: true,
  });
});

test("a resumed draft without progress opens at once", async () => {
  fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [CREATE]: () => json(200, draft()),
  });
  renderEntry();
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/1`));
  expect(screen.queryByText("You have an unfinished booking")).not.toBeInTheDocument();
});

test("a resumed draft with progress is offered: Continue opens its step", async () => {
  const user = userEvent.setup();
  fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [CREATE]: () => json(200, draft({ draftStep: 2, addOns: { cycle: 1 } })),
  });
  renderEntry();
  const card = await screen.findByRole("heading", { name: "You have an unfinished booking" });
  expect(card.parentElement).toHaveTextContent("Basic Plan · Items step · saved");
  expect(router.replace).not.toHaveBeenCalled();
  await user.click(screen.getByRole("button", { name: "Continue" }));
  expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/2`);
});

test("Start over cancels the draft with its version and opens a new one", async () => {
  const user = userEvent.setup();
  const api = fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [CREATE]: ({ body }) =>
      (body as { resumeDraft?: boolean }).resumeDraft
        ? json(200, draft({ draftStep: 2, version: 4 }))
        : json(201, draft({ id: otherBookingId })),
    [CANCEL]: () => json(200, draft({ status: "CANCELLED" })),
  });
  renderEntry();
  await user.click(await screen.findByRole("button", { name: "Start over" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${otherBookingId}/1`));
  expect(api.callsTo(CANCEL)[0]?.body).toEqual({ version: 4 });
  expect(api.callsTo(CREATE)[1]?.body).toEqual({ plan: "BASIC", locationId: "lpu" });
});

test("too many drafts: explains and lists the open bookings", async () => {
  fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [CREATE]: () => problem(409, { reason: "too-many-drafts" }),
    "GET /api/v1/bookings": () =>
      json(200, {
        bookings: [
          { ...priced(), pickupDate: "2027-05-15", pickupSlotId: "midday" },
          { ...draft({ id: otherBookingId, reference: "ECR-AAAA2222", status: "CANCELLED" }), pickupDate: null, pickupSlotId: null },
        ],
        nextBefore: null,
      }),
  });
  renderEntry();
  expect(
    await screen.findByRole("heading", { name: "You have too many unfinished bookings" }),
  ).toBeInTheDocument();
  const list = await screen.findByRole("list");
  expect(within(list).getAllByRole("listitem")).toHaveLength(1);
  expect(within(list).getByRole("link", { name: "Open" })).toHaveAttribute("href", `/book/${bookingId}`);
});

test("no network: says so and tries again", async () => {
  const user = userEvent.setup();
  let fail = true;
  fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [CREATE]: () => {
      if (fail) throw new TypeError("Failed to fetch");
      return json(201, draft());
    },
  });
  renderEntry();
  expect(await screen.findByRole("heading", { name: "We couldn't reach our server" })).toBeInTheDocument();
  fail = false;
  await user.click(screen.getByRole("button", { name: "Try again" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/1`));
});

// ---- Loading and errors of /book/<id> ----

test("while the booking loads, a skeleton says so", () => {
  fakeApi({ [REFRESH]: () => tokens("access-1"), [GET]: () => new Promise<Response>(() => {}) });
  renderStep("1");
  expect(screen.getByRole("status")).toHaveTextContent("Loading your booking…");
});

test("a booking that is not found (or someone else's) says so, without details", async () => {
  fakeApi({ [REFRESH]: () => tokens("access-1"), [GET]: () => problem(404) });
  renderStep("1");
  expect(await screen.findByRole("heading", { name: "We couldn't find this booking" })).toBeInTheDocument();
  // Outside an AuthProvider the link is a visitor's: through the login to /book.
  expect(screen.getByRole("link", { name: "Start a new booking" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
});

test("an id that is not a UUID is not sent to the API at all", async () => {
  const api = fakeApi({ [REFRESH]: () => tokens("access-1") });
  render(
    <WithSetup>
      <BookingFlowRoute bookingId="not-an-id">
        <StepRoute step="1" />
      </BookingFlowRoute>
    </WithSetup>,
  );
  expect(await screen.findByRole("heading", { name: "We couldn't find this booking" })).toBeInTheDocument();
  expect(api.calls).toEqual([]);
});

test("no network while loading: Try again loads it", async () => {
  const user = userEvent.setup();
  let fail = true;
  fakeApi({
    [REFRESH]: () => tokens("access-1"),
    [GET]: () => {
      if (fail) throw new TypeError("Failed to fetch");
      return json(200, draft());
    },
  });
  renderStep("1");
  expect(await screen.findByRole("alert")).toHaveTextContent("Check your internet connection");
  fail = false;
  await user.click(screen.getByRole("button", { name: "Try again" }));
  expect(await screen.findByRole("heading", { name: "Choose your plan" })).toBeInTheDocument();
});

// ---- Step 1 ----

test("step 1: Basic is chosen, Group and Custom are shown but can't be chosen", async () => {
  bookingApi(draft());
  renderStep("1");
  const basic = await screen.findByRole("radio", { name: /Basic Plan/ });
  expect(basic).toBeChecked();
  for (const name of [/Group Plan/, /Custom Plan/]) {
    const radio = screen.getByRole("radio", { name });
    expect(radio).toBeDisabled();
    expect(radio).not.toBeChecked();
    expect(radio).toHaveAccessibleDescription(/Coming soon/);
  }
  expect(screen.getAllByText("Coming soon")).toHaveLength(2);
});

test("step 1: Continue saves draftStep 2 and opens step 2", async () => {
  const user = userEvent.setup();
  const api = bookingApi(draft());
  renderStep("1");
  await user.click(await screen.findByRole("button", { name: "Continue" }));
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/2`));
  expect(api.callsTo(PATCH).map((call) => call.body)).toEqual([{ draftStep: 2, version: 1 }]);
});

// ---- Step 2 ----

test("step 2: the bundle, the add-ons with their bounds, and Continue to step 3", async () => {
  const user = userEvent.setup();
  bookingApi(draft({ draftStep: 2, addOns: { cycle: 20 } }));
  renderStep("2");
  await screen.findByRole("heading", { name: "Your items & add-ons" });
  const bundle = screen.getByRole("region", { name: "Included in Basic" });
  expect(within(bundle).getAllByRole("listitem")).toHaveLength(settings.plans.basic.includes.length);
  expect(within(bundle).getByText("Up to 2 included")).toBeInTheDocument();

  const addOnIds = settings.items.filter((item) => item.canBeAddOn).map((item) => item.id);
  const addOns = screen.getByRole("region", { name: "Add-ons" });
  expect(within(addOns).getAllByRole("group")).toHaveLength(addOnIds.length);

  const cooler = within(addOns).getByRole("group", { name: "Cooler" });
  expect(within(cooler).getByRole("button", { name: "Remove one: Cooler" })).toBeDisabled();
  const cycle = within(addOns).getByRole("group", { name: "Cycle" });
  expect(within(cycle).getByRole("button", { name: "Add one: Cycle" })).toBeDisabled();
  await user.click(within(cycle).getByRole("button", { name: "Remove one: Cycle" }));
  expect(within(cycle).getByRole("status")).toHaveTextContent("19");

  expect(screen.getByRole("button", { name: "Continue" })).toBeEnabled();
});

test("step 2: clicks are sent as one PATCH of the whole add-ons, with no price in it", async () => {
  const user = userEvent.setup();
  const api = bookingApi(draft({ draftStep: 2, addOns: { cooler: 1 } }));
  renderStep("2");
  const add = await screen.findByRole("button", { name: "Add one: Cycle" });
  await user.click(add);
  await user.click(add);
  await user.click(screen.getByRole("button", { name: "Remove one: Cooler" }));
  // The estimate follows at once, before anything is saved.
  expect(screen.getByText("Cycle × 2")).toBeInTheDocument();
  expect(api.callsTo(PATCH)).toHaveLength(0);

  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1), { timeout: 2000 });
  expect(api.callsTo(PATCH)[0]?.body).toEqual({ addOns: { cycle: 2 }, version: 1 });
  expect(await screen.findByText("Saved")).toBeInTheDocument();
  for (const call of api.calls) expect(priceKeysIn(call.body)).toEqual([]);
});

test("step 2: the summary shows an estimate, labelled as one", async () => {
  const user = userEvent.setup();
  bookingApi(draft({ draftStep: 2 }));
  renderStep("2");
  const summary = await screen.findByRole("region", { name: "Your booking" });
  expect(within(summary).getByText("Estimated total")).toBeInTheDocument();
  expect(within(summary).getByText(/An estimate/)).toBeInTheDocument();
  expect(within(summary).getByText("₹559", { selector: "[aria-live]" })).toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Add one: Cycle" }));
  expect(within(summary).getByText("₹858", { selector: "[aria-live]" })).toBeInTheDocument();
});

test("step 2: the note is saved when the field is left, and counts its characters", async () => {
  const user = userEvent.setup();
  const api = bookingApi(draft({ draftStep: 2 }));
  renderStep("2");
  const note = await screen.findByLabelText("Note for our team (optional)");
  expect(note).toHaveAttribute("maxlength", "500");
  await user.type(note, "Cycle has a lock");
  expect(screen.getByText("16/500")).toBeInTheDocument();
  expect(api.callsTo(PATCH)).toHaveLength(0);
  await user.tab();
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  expect(api.callsTo(PATCH)[0]?.body).toEqual({ customerNote: "Cycle has a lock", version: 1 });
});

test("step 2: packing is switched off with 'Coming soon' while features.packing is off", async () => {
  bookingApi(draft({ draftStep: 2 }));
  renderStep("2");
  const packing = await screen.findByRole("switch", { name: "Packing service" });
  expect(packing).toBeDisabled();
  expect(packing).toHaveAttribute("aria-checked", "false");
  expect(packing).toHaveAccessibleDescription(/Coming soon/);
});

test("step 2: with packing switched on in the settings, the switch saves it", async () => {
  const user = userEvent.setup();
  const api = bookingApi(draft({ draftStep: 2 }));
  const config = testConfig();
  renderStep("2", {
    ...config,
    packing: { available: true, pricePaise: settings.packing.pricePaise },
    calculatorRules: { ...config.calculatorRules, packingPaise: settings.packing.pricePaise },
  });
  const packing = await screen.findByRole("switch", { name: "Packing service" });
  expect(packing).toBeEnabled();
  await user.click(packing);
  expect(packing).toHaveAttribute("aria-checked", "true");
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1), { timeout: 2000 });
  expect(api.callsTo(PATCH)[0]?.body).toEqual({ packing: true, version: 1 });
});

test("step 2: Back to plans saves what is left first, then opens step 1", async () => {
  const user = userEvent.setup();
  const api = bookingApi(draft({ draftStep: 2 }));
  renderStep("2");
  await user.click(await screen.findByRole("button", { name: "Add one: Cooler" }));
  await user.click(screen.getByRole("button", { name: "← Back to plans" }));
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/1`));
  expect(api.callsTo(PATCH).map((call) => call.body)).toEqual([
    { addOns: { cooler: 1 }, version: 1 },
    { draftStep: 1, version: 2 },
  ]);
});

test("step 2: a version conflict loads the booking again and says so", async () => {
  // The add-ons are sent saveDelayMs after the last click. The test moves a fake clock instead of
  // waiting for the real one, so it does not depend on how busy the computer is: Testing Library
  // advances the fake timers while it waits (it looks for `jest` to know they are fake).
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
  vi.stubGlobal("jest", { advanceTimersByTime: (ms: number) => vi.advanceTimersByTime(ms) });
  try {
    const user = userEvent.setup({ advanceTimers: (ms) => vi.advanceTimersByTime(ms) });
    const api = bookingApi(draft({ draftStep: 2 }));
    renderStep("2");
    await screen.findByRole("heading", { name: "Your items & add-ons" });
    // Another tab changes the booking.
    api.stored = draft({ draftStep: 2, version: 7, addOns: { cooler: 2 } });
    await user.click(screen.getByRole("button", { name: "Add one: Cycle" }));
    // Nothing is sent before the delay, then exactly one change with the version last read.
    act(() => vi.advanceTimersByTime(saveDelayMs - 1));
    expect(api.callsTo(PATCH)).toHaveLength(0);
    expect(await screen.findByText(/changed in another tab/)).toBeInTheDocument();
    expect(api.callsTo(PATCH).map((call) => call.body)).toEqual([
      { addOns: { cycle: 1 }, version: 1 },
    ]);
    expect(api.callsTo(GET).length).toBeGreaterThanOrEqual(2);
    // The latest version is shown, and the next change uses its version.
    await waitFor(() => {
      const cooler = screen.getByRole("group", { name: "Cooler" });
      expect(within(cooler).getByRole("status")).toHaveTextContent("2");
      expect(within(screen.getByRole("group", { name: "Cycle" })).getByRole("status")).toHaveTextContent("0");
    });
    await user.click(screen.getByRole("button", { name: "Dismiss" }));
    expect(screen.queryByText(/changed in another tab/)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Add one: Cycle" }));
    await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(2));
    expect(api.callsTo(PATCH)[1]?.body).toEqual({ addOns: { cooler: 2, cycle: 1 }, version: 7 });
    expect(await screen.findByText("Saved")).toBeInTheDocument();
  } finally {
    vi.useRealTimers();
  }
});

test("step 2: a change that fails for the network stays, with Try again", async () => {
  const user = userEvent.setup();
  let fail = true;
  const api = bookingApi(draft({ draftStep: 2 }));
  const original = api.fetchMock.getMockImplementation();
  api.fetchMock.mockImplementation(async (input, init) => {
    if (fail && init?.method === "PATCH") throw new TypeError("Failed to fetch");
    return original!(input, init);
  });
  renderStep("2");
  await user.click(await screen.findByRole("button", { name: "Add one: Cycle" }));
  expect(await screen.findByRole("alert", {}, { timeout: 2000 })).toHaveTextContent("Not saved.");
  fail = false;
  await user.click(screen.getByRole("button", { name: "Try again" }));
  await waitFor(() => expect(api.stored.addOns).toEqual({ cycle: 1 }));
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
});

test("step 2: an add-on the API refuses is undone and explained", async () => {
  const user = userEvent.setup();
  bookingApi(draft({ draftStep: 2 }), {
    [PATCH]: () => problem(400, { reason: "add-on-not-available" }),
  });
  renderStep("2");
  await user.click(await screen.findByRole("button", { name: "Add one: Cycle" }));
  expect(await screen.findByRole("alert", {}, { timeout: 2000 })).toHaveTextContent(
    "One of the add-ons isn't available.",
  );
  expect(screen.queryByRole("button", { name: "Try again" })).not.toBeInTheDocument();
  await waitFor(() =>
    expect(within(screen.getByRole("group", { name: "Cycle" })).getByRole("status")).toHaveTextContent("0"),
  );
});

// ---- Steps that are not built, and bookings past the draft ----

test("a step whose earlier steps are not done leads back to the nearest one that can open", async () => {
  bookingApi(draft({ draftStep: 5 }));
  renderStep("5");
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/3`));
  expect(screen.queryByText(/placeholder/)).not.toBeInTheDocument();
});

test("a booking waiting for payment opens an earlier step by address, without a change", async () => {
  const api = bookingApi(priced());
  renderStep("2");
  expect(await screen.findByRole("heading", { level: 1, name: "Your items & add-ons" })).toBeInTheDocument();
  expect(router.replace).not.toHaveBeenCalled();
  expect(api.callsTo(PATCH)).toHaveLength(0);
});

test("a booking with a payment on its way opens step 5 from any step", async () => {
  bookingApi(
    priced({
      payment: { status: "CAPTURED", method: "UPI", amountPaise: 85700, refundedPaise: 0, capturedAt: null },
    }),
  );
  renderStep("2");
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/5`));
  expect(screen.queryByRole("button", { name: /Add one/ })).not.toBeInTheDocument();
});

test("a confirmed booking goes to its confirmation; a cancelled one offers a new booking", async () => {
  const api = bookingApi(priced({ status: "CONFIRMED" }));
  const { unmount } = renderStep("5");
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/confirmed`));
  unmount();
  api.stored = draft({ status: "CANCELLED" });
  renderStep("1");
  expect(await screen.findByRole("heading", { name: "This booking was cancelled" })).toBeInTheDocument();
  // Outside an AuthProvider the link is a visitor's: through the login to /book.
  expect(screen.getByRole("link", { name: "Start a new booking" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
});
