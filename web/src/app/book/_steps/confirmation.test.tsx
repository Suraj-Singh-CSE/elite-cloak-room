import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import type { BookingView } from "@/lib/api/booking-api";
import { resetClientForTests } from "@/lib/api/client";
import { bookingId, draft, priced, WithSetup } from "@/test/booking-fixtures";
import { fakeApi, json, tokens } from "@/test/fake-api";
import { metadata as bookLayoutMetadata } from "../layout";
import { BookingFlowRoute } from "../_flow/flow-route";
import { CheckoutHeader } from "../_flow/checkout-header";
import { ConfirmedRoute } from "./confirmation";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
const pathname = vi.hoisted(() => ({ value: "/book" }));
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({ bookingId }),
  usePathname: () => pathname.value,
}));

function confirmed(overrides: Partial<BookingView> = {}): BookingView {
  return priced({
    status: "CONFIRMED",
    version: 5,
    confirmedAt: "2027-01-01T10:05:00Z",
    payment: {
      status: "CAPTURED",
      method: "UPI",
      amountPaise: 85700,
      refundedPaise: 0,
      capturedAt: "2027-01-01T10:04:00Z",
    },
    ...overrides,
  });
}

function renderConfirmed(booking: BookingView) {
  fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("access-1"),
    [`GET /api/v1/bookings/${bookingId}`]: () => json(200, booking),
  });
  return render(
    <WithSetup>
      <CheckoutHeader />
      <BookingFlowRoute bookingId={bookingId}>
        <ConfirmedRoute />
      </BookingFlowRoute>
    </WithSetup>,
  );
}

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  pathname.value = `/book/${bookingId}/confirmed`;
});

afterEach(() => {
  vi.unstubAllGlobals();
});

test("C6 shows the Booking ID, the pick-up, the address, plan, storage and what was paid", async () => {
  renderConfirmed(confirmed({ addOns: { cycle: 1 } }));
  expect(
    await screen.findByRole("heading", { level: 1, name: /Booking confirmed!/ }),
  ).toBeInTheDocument();
  expect(screen.getByText("ECR-7K3M9QXD")).toBeInTheDocument();
  const summary = screen.getByRole("region", { name: "Booking summary" });
  const value = (label: string) =>
    within(summary).getByText(label).closest("div")?.querySelector("dd")?.textContent;
  expect(value("Pick-up")).toBe("Sat 15 May · 11 AM – 1 PM");
  expect(value("Address")).toMatch(/^BH-4, Room 512, /);
  expect(value("Plan")).toBe("Basic Plan · 60 days + Cycle × 1");
  expect(value("Storage")).toBe("15 May – 13 Jul · Drop-off: decide later");
  expect(value("Paid")).toBe("₹857 · UPI");

  const next = screen.getByRole("region", { name: "What happens next" });
  expect(within(next).getAllByRole("listitem")).toHaveLength(3);
  expect(within(next).getByText("We pick up on 15 May")).toBeInTheDocument();
  expect(within(next).getByText(/Between 11 AM – 1 PM/)).toBeInTheDocument();

  expect(screen.getByRole("link", { name: "Back to home" })).toHaveAttribute("href", "/");
  expect(screen.getByRole("button", { name: "Add to calendar" })).toBeInTheDocument();
  // Phase 4 and switched-off features are not shown.
  expect(screen.queryByText(/dashboard/i)).not.toBeInTheDocument();
  expect(screen.queryByText(/invoice/i)).not.toBeInTheDocument();
  expect(screen.queryByText(/referral/i)).not.toBeInTheDocument();
  // Nothing is promised that is not built: no messages are sent yet.
  expect(screen.queryByText(/sent the details/i)).not.toBeInTheDocument();
});

test("the Booking ID can be copied", async () => {
  const user = userEvent.setup();
  const writeText = vi.fn(() => Promise.resolve());
  Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
  renderConfirmed(confirmed());
  await user.click(await screen.findByRole("button", { name: "Copy Booking ID" }));
  expect(writeText).toHaveBeenCalledWith("ECR-7K3M9QXD");
  expect(await screen.findByText("Booking ID copied")).toBeInTheDocument();
});

test("the top bar shows every step done on the confirmation", async () => {
  renderConfirmed(confirmed());
  const steps = await screen.findByRole("navigation", { name: "Booking steps" });
  expect(within(steps).getAllByText(/, completed$/)).toHaveLength(5);
  expect(within(steps).queryByText(/current step/)).not.toBeInTheDocument();
});

test("later statuses show the confirmation too; a booking not paid goes to its step", async () => {
  const { unmount } = renderConfirmed(confirmed({ status: "IN_STORAGE" }));
  expect(
    await screen.findByRole("heading", { level: 1, name: /Booking confirmed!/ }),
  ).toBeInTheDocument();
  unmount();
  renderConfirmed(draft({ draftStep: 2 }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith(`/book/${bookingId}/2`));
  expect(screen.queryByRole("heading", { name: /Booking confirmed!/ })).not.toBeInTheDocument();
});

test("the confirmation, like all of /book, is kept out of search results", () => {
  expect(bookLayoutMetadata.robots).toEqual({ index: false, follow: true });
});
