import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { resetClientForTests } from "@/lib/api/client";
import { draft, priceKeysIn } from "@/test/booking-fixtures";
import { problem } from "@/test/fake-api";
import { AVAILABILITY, PATCH, renderStep, visitApi } from "@/test/visit-api";
import { home, homeId, hostel, hostelId, pickupVisit } from "@/test/visit-fixtures";
import { bookingSteps } from ".";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({}),
  usePathname: () => "/book",
}));

const weekPaise = settings.storage.extraWeekPaise;
const basicPaise = settings.plans.basic.pricePaise;

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  router.push.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2027-05-10T04:30:00Z"));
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

/** A draft at step 4: picked up on Sat 15 May 2027, so 60 days end on 13 Jul. */
const step4 = (overrides = {}) =>
  draft({ draftStep: 4, pickup: pickupVisit(), includedUntil: "2027-07-13", ...overrides });

function day(name: RegExp) {
  return screen.getByRole("button", { name });
}

function summary() {
  return screen.getByRole("region", { name: "Your booking" });
}

async function pickDateNow(user: ReturnType<typeof userEvent.setup>) {
  await user.click(await screen.findByRole("radio", { name: /Pick a date now/ }));
  return screen.findByRole("button", { name: /^Tuesday, 13 July 2027, available, last included day/ });
}

test("step 4: the included days from the pick-up date, and Decide later chosen first", async () => {
  visitApi(step4());
  renderStep("4");
  const period = await screen.findByRole("region", { name: "Storage period" });
  expect(within(period).getByText("60 days included")).toBeInTheDocument();
  expect(within(period).getByText("15 May – 13 Jul 2027")).toBeInTheDocument();
  expect(within(period).getByText("Included")).toBeInTheDocument();
  expect(screen.getByRole("radio", { name: /Decide later \(recommended\)/ })).toBeChecked();
  expect(screen.getByText(/We'll remind you 7 days before your storage ends/)).toBeInTheDocument();
  // No return calendar until "Pick a date now".
  expect(screen.queryByRole("grid")).not.toBeInTheDocument();
  expect(within(summary()).getByText("60 days (15 May – 13 Jul) · Drop-off: decide later")).toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Continue to review" })).toBeInTheDocument();
});

test("step 4: extra weeks with Decide later are shown at once and sent as one change", async () => {
  const user = userEvent.setup();
  const api = visitApi(step4());
  renderStep("4");
  const weeks = await screen.findByRole("group", { name: "Extra weeks" });
  expect(within(weeks).getByRole("button", { name: "Remove one: Extra weeks" })).toBeDisabled();
  await user.click(within(weeks).getByRole("button", { name: "Add one: Extra weeks" }));
  await user.click(within(weeks).getByRole("button", { name: "Add one: Extra weeks" }));
  // The estimate follows before anything is saved.
  expect(within(summary()).getByText("60 days (15 May – 13 Jul) · 2 extra weeks · Drop-off: decide later")).toBeInTheDocument();
  expect(within(summary()).getByText(formatRupees(2 * weekPaise))).toBeInTheDocument();
  expect(within(summary()).getByText(formatRupees(basicPaise + 2 * weekPaise))).toBeInTheDocument();
  expect(api.callsTo(PATCH)).toHaveLength(0);
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1), { timeout: 2000 });
  const body = api.callsTo(PATCH)[0]?.body;
  expect(body).toEqual({ return: { decideLater: true, extraWeeks: 2 }, version: 1 });
  expect(priceKeysIn(body)).toEqual([]);
});

test("step 4: the return calendar shows the included days, the last one and the extra weeks", async () => {
  const user = userEvent.setup();
  const api = visitApi(step4());
  renderStep("4");
  const last = await pickDateNow(user);
  expect(screen.getByRole("grid", { name: "July 2027" })).toBeInTheDocument();
  const call = api.callsTo(AVAILABILITY)[0]!;
  expect(Object.fromEntries(call.query)).toEqual({
    kind: "RETURN",
    from: "2027-07-01",
    to: "2027-07-31",
    pickupDate: "2027-05-15",
  });
  expect(last).toHaveTextContent("13Last day");
  expect(day(/^Monday, 12 July 2027, available$/)).toHaveTextContent(/^12$/);
  expect(day(/^Wednesday, 14 July 2027, available, 1 extra week$/)).toHaveTextContent("14+1 wk");
  expect(day(/^Wednesday, 21 July 2027, available, 2 extra weeks$/)).toHaveTextContent("21+2 wk");
  expect(screen.getByText("Storage ends 13 Jul")).toBeInTheDocument();
  // Back to May: the day after the pick-up is the first date; earlier ones cannot be chosen.
  for (let i = 0; i < 2; i += 1) await user.click(screen.getByRole("button", { name: "Previous month" }));
  await screen.findByRole("grid", { name: "May 2027" });
  expect(await screen.findByRole("button", { name: /^Sunday, 16 May 2027, available/ })).not.toHaveAttribute(
    "aria-disabled",
  );
  expect(day(/^Saturday, 15 May 2027, too soon to book/)).toHaveAttribute("aria-disabled", "true");
  expect(screen.getByRole("button", { name: "Previous month" })).toBeDisabled();
});

test("step 4: a date after the included days previews its extra weeks, then the return is saved", async () => {
  const user = userEvent.setup();
  const api = visitApi(step4());
  renderStep("4");
  await pickDateNow(user);
  await user.click(day(/^Wednesday, 21 July 2027/));
  expect(
    screen.getByText(
      `This date is after your 60 included days: 2 extra weeks, about ${formatRupees(2 * weekPaise)}. We work out the final price when you review and pay.`,
    ),
  ).toBeInTheDocument();
  const weeks = screen.getByRole("group", { name: "Extra weeks" });
  expect(within(weeks).getByRole("status")).toHaveTextContent("2");
  expect(within(weeks).getByRole("button", { name: "Add one: Extra weeks" })).toBeDisabled();
  expect(screen.getByText("Set by your drop-off date")).toBeInTheDocument();
  expect(within(summary()).getByText(formatRupees(basicPaise + 2 * weekPaise))).toBeInTheDocument();

  const address = screen.getByRole("region", { name: "Drop-off address" });
  expect(within(address).getByRole("checkbox", { name: "Same as pick-up address (BH-4, Room 512)" })).toBeChecked();
  expect(api.callsTo(PATCH)).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "2 – 4 PM Available" }));
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  expect(api.callsTo(PATCH)[0]?.body).toEqual({
    return: { date: "2027-07-21", slotId: "afternoon", addressId: hostelId },
    version: 1,
  });
  expect(
    await within(summary()).findByText("60 days (15 May – 13 Jul) · 2 extra weeks · Drop-off: Wed 21 Jul · 2 – 4 PM"),
  ).toBeInTheDocument();
});

test("step 4: a different drop-off address is one of the saved ones", async () => {
  const user = userEvent.setup();
  const api = visitApi(step4(), { addresses: [hostel, home] });
  renderStep("4");
  await pickDateNow(user);
  await user.click(day(/^Tuesday, 13 July 2027/));
  await user.click(screen.getByRole("button", { name: "9 – 11 AM Available" }));
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  await user.click(screen.getByRole("checkbox", { name: /Same as pick-up address/ }));
  const list = screen.getByRole("group", { name: "Your saved addresses" });
  expect(within(list).getByRole("radio", { name: /12 MG Road/ })).toBeChecked();
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(2));
  expect(api.callsTo(PATCH)[1]?.body).toEqual({
    return: { date: "2027-07-13", slotId: "morning", addressId: homeId },
    version: 2,
  });
  expect(within(summary()).getAllByText("Free")).toHaveLength(2);
});

test("step 4: Decide later after a date removes the return visit", async () => {
  const user = userEvent.setup();
  const api = visitApi(
    step4({
      return: { ...pickupVisit(), kind: "RETURN", date: "2027-07-13", slotId: "morning", start: "09:00", end: "11:00" },
    }),
  );
  renderStep("4");
  expect(await screen.findByRole("radio", { name: /Pick a date now/ })).toBeChecked();
  expect(await screen.findByRole("button", { name: "9 – 11 AM Selected" })).toHaveAttribute("aria-pressed", "true");
  await user.click(screen.getByRole("radio", { name: /Decide later/ }));
  await waitFor(() => expect(api.callsTo(PATCH)).toHaveLength(1));
  expect(api.callsTo(PATCH)[0]?.body).toEqual({ return: { decideLater: true, extraWeeks: 0 }, version: 1 });
  expect(screen.queryByRole("grid")).not.toBeInTheDocument();
});

test("step 4: leaving with Pick a date now but no date stays and says what is missing", async () => {
  const user = userEvent.setup();
  const api = visitApi(step4());
  renderStep("4");
  await pickDateNow(user);
  // Step 5 is not built in this part, so its Continue is held; "Back" saves the step first too.
  expect(screen.getByRole("button", { name: "Continue to review" })).toBeDisabled();
  await user.click(screen.getByRole("button", { name: "← Back to pick-up" }));
  expect(
    await screen.findByText("Choose a drop-off date and time slot, or choose “Decide later”."),
  ).toBeInTheDocument();
  expect(router.push).not.toHaveBeenCalled();
  expect(api.callsTo(PATCH)).toHaveLength(0);
  await user.click(screen.getByRole("radio", { name: /Decide later/ }));
  await user.click(screen.getByRole("button", { name: "← Back to pick-up" }));
  await waitFor(() => expect(router.push).toHaveBeenCalledWith(expect.stringMatching(/\/3$/)));
});

test("step 4: a refused return date says why and loads the dates again", async () => {
  const user = userEvent.setup();
  const api = visitApi(step4(), {
    overrides: { [PATCH]: () => problem(409, { reason: "slot-closed", visit: "RETURN" }) },
  });
  renderStep("4");
  await pickDateNow(user);
  await user.click(day(/^Tuesday, 13 July 2027/));
  await user.click(screen.getByRole("button", { name: "9 – 11 AM Available" }));
  expect(await screen.findByText(/We don't visit on this date\. Choose another one\. We've updated/)).toBeInTheDocument();
  await waitFor(() => expect(api.callsTo(AVAILABILITY)).toHaveLength(2));
});

test("step 4 may be continued once the pick-up is set; Decide later is a return of null", () => {
  const storage = bookingSteps.steps.find((definition) => definition.step === 4)!;
  const pickup = bookingSteps.steps.find((definition) => definition.step === 3)!;
  expect(storage.built && pickup.built).toBe(true);
  expect(pickup.canContinue?.(draft())).toBe(false);
  expect(pickup.canContinue?.(step4())).toBe(true);
  expect(storage.canContinue?.(step4())).toBe(true);
});
