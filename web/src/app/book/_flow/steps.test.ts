import { expect, test } from "vitest";
import { draft, priced } from "@/test/booking-fixtures";
import { bookingSteps } from "../_steps";
import { screenFor } from "./step-screen";
import {
  canOpenStep,
  nearestOpenStep,
  nextOpenStep,
  nextStepIsBuilt,
  parseStep,
  type StepRegistry,
} from "./steps";

test.each([
  ["1", 1],
  ["5", 5],
  ["0", null],
  ["6", null],
  ["2?x", null],
  ["02", null],
  [undefined, null],
] as const)("the address part %s is step %s", (value, step) => {
  expect(parseStep(value)).toBe(step);
});

test("in a production build only the built steps open; step 4 needs the pick-up", () => {
  const booking = draft({ draftStep: 5 });
  for (const step of [1, 2, 3] as const) expect(canOpenStep(bookingSteps, booking, step, false)).toBe(true);
  expect(canOpenStep(bookingSteps, booking, 4, false)).toBe(false);
  expect(nearestOpenStep(bookingSteps, booking, 4, false)).toBe(3);
  expect(nextOpenStep(bookingSteps, booking, 2, false)).toBe(3);
  expect(nextOpenStep(bookingSteps, booking, 3, false)).toBeNull();

  const withPickup = draft({ draftStep: 5, pickup: priced().pickup });
  expect(canOpenStep(bookingSteps, withPickup, 4, false)).toBe(true);
  expect(nextOpenStep(bookingSteps, withPickup, 3, false)).toBe(4);
  expect(nextStepIsBuilt(bookingSteps, 3, false)).toBe(true);
});

test("next dev shows the placeholders of steps that are not built", () => {
  const withPickup = draft({ pickup: priced().pickup });
  expect(canOpenStep(bookingSteps, withPickup, 5, true)).toBe(true);
  expect(nextStepIsBuilt(bookingSteps, 4, true)).toBe(true);
});

test("a step opens only when every step before it can continue", () => {
  const registry: StepRegistry = {
    ...bookingSteps,
    steps: bookingSteps.steps.map((definition) =>
      definition.step === 3
        ? { ...definition, built: true, canContinue: (booking) => booking.pickup !== null }
        : { ...definition, built: true },
    ),
  };
  expect(canOpenStep(registry, draft(), 3, false)).toBe(true);
  expect(canOpenStep(registry, draft(), 4, false)).toBe(false);
  expect(nearestOpenStep(registry, draft(), 5, false)).toBe(3);
  expect(canOpenStep(registry, priced({ status: "DRAFT" }), 5, false)).toBe(true);
});

test("each status gets its screen", () => {
  expect(screenFor(bookingSteps, draft(), 2, false)).toEqual({ kind: "step", step: 2 });
  expect(screenFor(bookingSteps, draft(), 4, false)).toEqual({ kind: "redirect", step: 3 });
  // A priced booking shows step 5, and its earlier steps by address (C5's Edit)…
  expect(screenFor(bookingSteps, priced(), 5, false)).toEqual({ kind: "step", step: 5 });
  for (const step of [1, 2, 3, 4] as const) {
    expect(screenFor(bookingSteps, priced(), step, false)).toEqual({ kind: "step", step });
  }
  // …but not one the booking cannot open, nor any while a payment is on its way.
  expect(screenFor(bookingSteps, priced({ pickup: null }), 4, false)).toEqual({
    kind: "redirect",
    step: 5,
  });
  const paying = priced({
    payment: { status: "AUTHORIZED", method: null, amountPaise: 85700, refundedPaise: 0, capturedAt: null },
  });
  expect(screenFor(bookingSteps, paying, 2, false)).toEqual({ kind: "redirect", step: 5 });
  expect(screenFor(bookingSteps, priced({ status: "CONFIRMED" }), 5, false)).toEqual({
    kind: "confirmed",
  });
  expect(screenFor(bookingSteps, draft({ status: "CANCELLED" }), 1, false)).toEqual({
    kind: "closed",
  });
  expect(screenFor(bookingSteps, draft({ status: "EXPIRED" }), 1, false)).toEqual({
    kind: "closed",
  });
});
