import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { settings } from "@elite-cloak-room/config";
import { resetClientForTests } from "@/lib/api/client";
import { bookingId, draft, priceKeysIn, testConfig } from "@/test/booking-fixtures";
import { json, problem } from "@/test/fake-api";
import {
  ADDRESSES,
  AVAILABILITY,
  CREATE_ADDRESS,
  PATCH,
  pickupWindow,
  renderStep,
  visitApi,
} from "@/test/visit-api";
import { home, hostel, hostelId, homeId, newId, pickupVisit } from "@/test/visit-fixtures";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({}),
  usePathname: () => "/book",
}));

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  router.push.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  // Only the clock: "today" in India is 10 May 2027, as the fake API says.
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2027-05-10T04:30:00Z"));
  // jsdom does not have the methods of <dialog>.
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    this.removeAttribute("open");
  };
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const step3 = () => draft({ draftStep: 3 });

function day(name: RegExp | string) {
  return screen.getByRole("button", { name });
}

async function openCalendar() {
  await screen.findByRole("heading", { name: "When & where should we pick up?" });
  await screen.findByRole("button", { name: /^Saturday, 15 May 2027, available/ });
}

test("step 3: the saved addresses with the default chosen, and the live campus", async () => {
  visitApi(step3(), { addresses: [home, { ...hostel, isDefault: true }] });
  renderStep("3");
  const card = await screen.findByRole("region", { name: "Pick-up address" });
  expect(within(card).getByRole("group", { name: "Campus" })).toHaveTextContent("LPU Campus, Phagwara");
  expect(within(card).getByText("LIVE")).toBeInTheDocument();
  const list = within(card).getByRole("group", { name: "Your saved addresses" });
  await waitFor(() => expect(within(list).getAllByRole("radio")).toHaveLength(2));
  expect(within(list).getByRole("radio", { name: /BH-4, Room 512/ })).toBeChecked();
  expect(within(list).getByRole("radio", { name: /12 MG Road, Sector 5/ })).not.toBeChecked();
  expect(within(list).getByText("Default")).toBeInTheDocument();
  expect(within(list).getByRole("button", { name: "Edit BH-4, Room 512" })).toBeInTheDocument();
});

test("step 3: the add-address pop-up checks the fields as the API does, then saves", async () => {
  const user = userEvent.setup();
  const api = visitApi(step3(), { addresses: [] });
  renderStep("3");
  expect(
    await screen.findByText("You haven't saved an address yet. Add your hostel room to continue."),
  ).toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Add a new address" }));
  const dialog = await screen.findByRole("dialog", { name: "Add a new address" });
  expect(within(dialog).getByRole("radio", { name: "Hostel" })).toBeChecked();
  expect(within(dialog).getByRole("group", { name: "Campus" })).toHaveTextContent("LPU Campus");

  await user.click(within(dialog).getByRole("button", { name: "Save address" }));
  expect(within(dialog).getByText("Enter the hostel or block.")).toBeInTheDocument();
  expect(within(dialog).getByText("Enter the room number.")).toBeInTheDocument();
  expect(within(dialog).getByRole("textbox", { name: "Hostel / block" })).toHaveFocus();
  expect(api.callsTo(CREATE_ADDRESS)).toHaveLength(0);

  // Home asks for the street address and a PIN code of 6 digits not starting with 0.
  await user.click(within(dialog).getByRole("radio", { name: "Home" }));
  await user.type(within(dialog).getByRole("textbox", { name: "House / flat" }), "12 MG Road");
  await user.type(within(dialog).getByRole("textbox", { name: "Street / area" }), "Sector 5");
  await user.type(within(dialog).getByRole("textbox", { name: "City" }), "Phagwara");
  await user.type(within(dialog).getByRole("textbox", { name: "State" }), "Punjab");
  await user.type(within(dialog).getByRole("textbox", { name: "PIN code" }), "012345");
  await user.click(within(dialog).getByRole("button", { name: "Save address" }));
  expect(
    within(dialog).getByText("Enter a 6-digit PIN code that doesn't start with 0."),
  ).toBeInTheDocument();
  expect(api.callsTo(CREATE_ADDRESS)).toHaveLength(0);

  await user.click(within(dialog).getByRole("radio", { name: "Hostel" }));
  await user.type(within(dialog).getByRole("textbox", { name: "Hostel / block" }), "  BH-6  ");
  await user.type(within(dialog).getByRole("textbox", { name: "Room number" }), "218");
  // The first address is the default anyway.
  expect(within(dialog).getByRole("checkbox", { name: "Set as my default address" })).toBeChecked();
  await user.click(within(dialog).getByRole("button", { name: "Save address" }));

  await waitFor(() => expect(api.callsTo(CREATE_ADDRESS)).toHaveLength(1));
  expect(api.callsTo(CREATE_ADDRESS)[0]?.body).toEqual({
    kind: "HOSTEL",
    locationId: "lpu",
    hostel: "BH-6",
    room: "218",
    makeDefault: true,
  });
  await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  expect(screen.getByRole("radio", { name: /BH-6, Room 218/ })).toBeChecked();
});

test("step 3: an address the API refuses shows the API's reason", async () => {
  const user = userEvent.setup();
  visitApi(step3(), {
    overrides: { [CREATE_ADDRESS]: () => problem(409, { reason: "too-many-addresses" }) },
  });
  renderStep("3");
  await user.click(await screen.findByRole("button", { name: "Add a new address" }));
  const dialog = await screen.findByRole("dialog");
  await user.type(within(dialog).getByRole("textbox", { name: "Hostel / block" }), "BH-6");
  await user.type(within(dialog).getByRole("textbox", { name: "Room number" }), "218");
  await user.click(within(dialog).getByRole("button", { name: "Save address" }));
  expect(await within(dialog).findByRole("alert")).toHaveTextContent(
    "You've saved the most addresses allowed. Remove one first.",
  );
});

test("step 3: the calendar shows each state of the API, disabled where nothing can be booked", async () => {
  visitApi(step3(), {
    window: {
      ...pickupWindow,
      dates: {
        "2027-05-17": { state: "FULL" },
        "2027-05-18": { state: "FEW_LEFT", slots: { morning: "FEW_LEFT", evening: "FULL" } },
        "2027-05-19": { state: "CLOSED" },
      },
    },
  });
  renderStep("3");
  await openCalendar();
  const grid = screen.getByRole("grid", { name: "May 2027" });
  expect(within(grid).getAllByRole("columnheader").map((cell) => cell.textContent)).toEqual([
    "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun",
  ]);
  expect(day(/^Sunday, 9 May 2027, in the past/)).toHaveAttribute("aria-disabled", "true");
  expect(day(/^Monday, 10 May 2027, too soon to book/)).toHaveAttribute("aria-disabled", "true");
  expect(day(/^Tuesday, 11 May 2027, too soon to book/)).toHaveAttribute("aria-disabled", "true");
  expect(day(/^Wednesday, 12 May 2027, available, free pick-up$/)).not.toHaveAttribute("aria-disabled");
  expect(day(/^Monday, 17 May 2027, fully booked/)).toHaveAttribute("aria-disabled", "true");
  expect(day(/^Monday, 17 May 2027/)).toHaveTextContent("17Full");
  expect(day(/^Tuesday, 18 May 2027, few places left/)).toHaveTextContent("18Few left");
  expect(day(/^Wednesday, 19 May 2027, closed/)).toHaveAttribute("aria-disabled", "true");
  // With today's settings there is no early-bird or same-day line anywhere.
  expect(screen.queryByText(/−10%/)).not.toBeInTheDocument();
  expect(screen.getByText("Free when booked 2+ days ahead")).toBeInTheDocument();
  expect(screen.getByRole("list")).toHaveTextContent("SelectedNot available");
});

test("step 3: early-bird labels only while the switch is on, from 14 days ahead", async () => {
  const config = testConfig();
  visitApi(step3());
  renderStep(
    "3",
    testConfig({
      visitRules: { ...config.visitRules, earlyBird: { ...config.visitRules.earlyBird, available: true } },
    }),
  );
  await openCalendar();
  const fromDays = settings.discounts.earlyBird.fromDaysAhead;
  expect(fromDays).toBe(14);
  // 10 May + 14 = 24 May.
  expect(day(/^Sunday, 23 May 2027/)).not.toHaveTextContent("−10%");
  expect(day(/^Monday, 24 May 2027/)).toHaveTextContent("24−10%");
  expect(day(/^Monday, 24 May 2027/)).toHaveAccessibleName(/early-bird 10% off/);
  expect(screen.getByText(/14\+ days ahead −10%/)).toBeInTheDocument();
  expect(screen.getByText("Early-bird −10% (14+ days ahead)")).toBeInTheDocument();
});

test("step 3: arrow keys move between dates, and months page within the booking window", async () => {
  const user = userEvent.setup();
  const api = visitApi(step3());
  renderStep("3");
  await openCalendar();
  expect(screen.getByRole("button", { name: "Previous month" })).toBeDisabled();
  // The first date that can be booked is the one in the tab order.
  const first = day(/^Wednesday, 12 May 2027/);
  expect(first).toHaveAttribute("tabindex", "0");
  first.focus();
  await user.keyboard("{ArrowRight}");
  expect(day(/^Thursday, 13 May 2027/)).toHaveFocus();
  await user.keyboard("{ArrowDown}");
  expect(day(/^Thursday, 20 May 2027/)).toHaveFocus();
  await user.keyboard("{End}");
  expect(day(/^Sunday, 23 May 2027/)).toHaveFocus();
  await user.keyboard("{PageDown}");
  expect(await screen.findByRole("grid", { name: "June 2027" })).toBeInTheDocument();
  await waitFor(() => expect(day(/^Wednesday, 23 June 2027/)).toHaveFocus());

  const months = () => api.callsTo(AVAILABILITY).map((call) => call.query.get("from"));
  expect(months()).toEqual(["2027-05-01", "2027-06-01"]);
  expect(api.callsTo(AVAILABILITY)[1]?.query.get("to")).toBe("2027-06-30");
  expect(api.callsTo(AVAILABILITY)[1]?.query.get("kind")).toBe("PICKUP");

  await user.click(screen.getByRole("button", { name: "Next month" }));
  await user.click(await screen.findByRole("button", { name: "Next month" }));
  expect(await screen.findByRole("grid", { name: "August 2027" })).toBeInTheDocument();
  // 8 Aug is the last date of the window.
  expect(screen.getByRole("button", { name: "Next month" })).toBeDisabled();
  // Back to May: the months already loaded are not asked for again.
  await user.click(screen.getByRole("button", { name: "Previous month" }));
  await user.click(screen.getByRole("button", { name: "Previous month" }));
  await user.click(screen.getByRole("button", { name: "Previous month" }));
  await screen.findByRole("grid", { name: "May 2027" });
  expect(months()).toEqual(["2027-05-01", "2027-06-01", "2027-07-01", "2027-08-01"]);
});

test("step 3: the slots of the chosen date, Few left and Full, then the pick-up is saved", async () => {
  const user = userEvent.setup();
  const api = visitApi(step3(), {
    window: {
      ...pickupWindow,
      dates: { "2027-05-15": { state: "AVAILABLE", slots: { afternoon: "FEW_LEFT", evening: "FULL" } } },
    },
  });
  renderStep("3");
  await openCalendar();
  const slots = screen.getByRole("region", { name: "Time slot" });
  expect(within(slots).getByText("Choose a date first.")).toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Continue" })).toBeDisabled();

  await user.click(day(/^Saturday, 15 May 2027/));
  expect(within(slots).getByText("Saturday, 15 May")).toBeInTheDocument();
  expect(day(/^Saturday, 15 May 2027/)).toHaveTextContent("15Free");
  expect(day(/^Saturday, 15 May 2027/).parentElement).toHaveAttribute("aria-selected", "true");
  const full = within(slots).getByRole("button", { name: "4 – 6 PM Full" });
  expect(full).toHaveAttribute("aria-disabled", "true");
  await user.click(full);
  expect(within(slots).getByRole("button", { name: "2 – 4 PM Few left" })).toBeInTheDocument();
  expect(api.callsTo(PATCH)).toHaveLength(0);

  await user.click(within(slots).getByRole("button", { name: "11 AM – 1 PM Available" }));
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  const body = api.callsTo(PATCH)[0]?.body;
  expect(body).toEqual({
    pickup: { date: "2027-05-15", slotId: "midday", addressId: hostelId },
    version: 1,
  });
  expect(priceKeysIn(body)).toEqual([]);
  expect(within(slots).getByRole("button", { name: "11 AM – 1 PM Selected" })).toHaveAttribute(
    "aria-pressed",
    "true",
  );

  // The summary shows the pick-up as in the design, and Continue opens step 4.
  const summary = screen.getByRole("region", { name: "Your booking" });
  expect(within(summary).getByText("BH-4, Room 512 · Sat 15 May · 11 AM – 1 PM")).toBeInTheDocument();
  // On the right of the pick-up and of "Storage & return" (no extra weeks), as in C3–C4.
  expect(within(summary).getAllByText("Free")).toHaveLength(2);
  expect(within(summary).getByText("60 days (15 May – 13 Jul) · Drop-off: decide later")).toBeInTheDocument();
  const next = screen.getByRole("button", { name: "Continue" });
  await waitFor(() => expect(next).toBeEnabled());
  await user.click(next);
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(`/book/${bookingId}/4`));
  expect(api.callsTo(PATCH).at(-1)?.body).toEqual({ draftStep: 4, version: 2 });
});

test("step 3: another address of the list changes the saved pick-up", async () => {
  const user = userEvent.setup();
  const api = visitApi(draft({ draftStep: 3, pickup: pickupVisit() }), { addresses: [hostel, home] });
  renderStep("3");
  await openCalendar();
  await user.click(await screen.findByRole("radio", { name: /12 MG Road/ }));
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  expect(api.callsTo(PATCH)[0]?.body).toEqual({
    pickup: { date: "2027-05-15", slotId: "midday", addressId: homeId },
    version: 1,
  });
});

test("step 3: a slot the API refuses says why, loads the dates again and asks for another slot", async () => {
  const user = userEvent.setup();
  const api = visitApi(step3(), {
    overrides: {
      [PATCH]: () => problem(409, { reason: "slot-too-soon", visit: "PICKUP" }),
    },
  });
  renderStep("3");
  await openCalendar();
  await user.click(day(/^Saturday, 15 May 2027/));
  await user.click(screen.getByRole("button", { name: "9 – 11 AM Available" }));
  const slots = screen.getByRole("region", { name: "Time slot" });
  expect(await within(slots).findByRole("alert")).toHaveTextContent(
    "This date or time slot is too soon. Choose a later one. We've updated the dates and slots.",
  );
  await waitFor(() => expect(api.callsTo(AVAILABILITY)).toHaveLength(2));
  expect(within(slots).getByRole("button", { name: "9 – 11 AM Available" })).toHaveAttribute(
    "aria-pressed",
    "false",
  );
  await user.click(within(slots).getByRole("button", { name: "Or try another date →" }));
  expect(day(/^Saturday, 15 May 2027/)).toHaveFocus();
});

test("step 3: slot-full names the slot, as C9 shows it", async () => {
  const user = userEvent.setup();
  visitApi(step3(), {
    overrides: { [PATCH]: () => problem(409, { reason: "slot-full", visit: "PICKUP" }) },
  });
  renderStep("3");
  await openCalendar();
  await user.click(day(/^Saturday, 15 May 2027/));
  await user.click(screen.getByRole("button", { name: "11 AM – 1 PM Available" }));
  expect(
    await screen.findByText(
      "Sorry, 11 AM – 1 PM just got full. Please pick another slot — your other details are saved.",
    ),
  ).toBeInTheDocument();
});

test("step 3: a saved address that is gone loads the list again", async () => {
  const user = userEvent.setup();
  let list = [hostel];
  const api = visitApi(step3(), {
    overrides: {
      [ADDRESSES]: () => json(200, { addresses: list }),
      [PATCH]: () => {
        list = [{ ...hostel, id: newId, hostel: "BH-6" }];
        return problem(404, { reason: "address-not-found" });
      },
    },
  });
  renderStep("3");
  await openCalendar();
  await user.click(day(/^Saturday, 15 May 2027/));
  await user.click(screen.getByRole("button", { name: "11 AM – 1 PM Available" }));
  expect(await screen.findByText(/isn't in your saved addresses/)).toBeInTheDocument();
  await waitFor(() => expect(api.callsTo(ADDRESSES)).toHaveLength(2));
  expect(await screen.findByRole("radio", { name: /BH-6, Room 512/ })).toBeChecked();
});

test("step 3: Continue with a date but no slot stays and asks for the slot", async () => {
  const user = userEvent.setup();
  const api = visitApi(draft({ draftStep: 3, pickup: pickupVisit() }), {
    window: { ...pickupWindow, dates: { "2027-05-17": { state: "AVAILABLE", slots: { midday: "FULL" } } } },
  });
  renderStep("3");
  await openCalendar();
  // The slot of the old date is not free on the new one: it has to be chosen again.
  await user.click(day(/^Monday, 17 May 2027/));
  await user.click(screen.getByRole("button", { name: "Continue" }));
  expect(await screen.findByText("Choose a time slot to save your pick-up.")).toBeInTheDocument();
  expect(router.push).not.toHaveBeenCalled();
  expect(api.callsTo(PATCH)).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "9 – 11 AM Available" }));
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
});

test("step 3: Edit opens the pop-up with the address and saves it with PATCH", async () => {
  const user = userEvent.setup();
  const api = visitApi(draft({ draftStep: 3, pickup: pickupVisit() }), {
    overrides: {
      [`PATCH /api/v1/addresses/${hostelId}`]: ({ body }) =>
        json(200, { ...hostel, ...(body as object), isDefault: true }),
    },
  });
  renderStep("3");
  await user.click(await screen.findByRole("button", { name: "Edit BH-4, Room 512" }));
  const dialog = await screen.findByRole("dialog", { name: "Edit address" });
  const room = within(dialog).getByRole("textbox", { name: "Room number" });
  expect(room).toHaveValue("512");
  // The default address has no "Set as my default address".
  expect(within(dialog).queryByRole("checkbox")).not.toBeInTheDocument();
  await user.clear(room);
  await user.type(room, "514");
  await user.click(within(dialog).getByRole("button", { name: "Save address" }));
  await waitFor(() => expect(api.callsTo(`PATCH /api/v1/addresses/${hostelId}`)).toHaveLength(1));
  expect(api.callsTo(`PATCH /api/v1/addresses/${hostelId}`)[0]?.body).toEqual({
    kind: "HOSTEL",
    locationId: "lpu",
    hostel: "BH-4",
    room: "514",
    landmark: "Near the main gate",
  });
  expect(await screen.findByRole("radio", { name: /BH-4, Room 514/ })).toBeChecked();
  // The pick-up keeps a copy of the address: it is saved again with the new text.
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  expect(api.callsTo(PATCH)[0]?.body).toEqual({
    pickup: { date: "2027-05-15", slotId: "midday", addressId: hostelId },
    version: 1,
  });
});

test("step 3: at the end of a month with nothing left to book, the next month opens", async () => {
  vi.setSystemTime(new Date("2027-05-30T04:30:00Z"));
  const api = visitApi(step3(), {
    window: { today: "2027-05-30", firstDate: "2027-06-01", lastDate: "2027-08-28" },
  });
  renderStep("3");
  expect(await screen.findByRole("grid", { name: "June 2027" })).toBeInTheDocument();
  expect(await screen.findByRole("button", { name: /^Tuesday, 1 June 2027, available/ })).toHaveAttribute(
    "tabindex",
    "0",
  );
  expect(api.callsTo(AVAILABILITY).map((call) => call.query.get("from"))).toEqual([
    "2027-05-01",
    "2027-06-01",
  ]);
  // May can still be looked at.
  expect(screen.getByRole("button", { name: "Previous month" })).toBeEnabled();
});
