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

test("in a production build only the built steps open; steps 3–5 lead back to step 2", () => {
  const booking = draft({ draftStep: 5 });
  expect(canOpenStep(bookingSteps, booking, 1, false)).toBe(true);
  expect(canOpenStep(bookingSteps, booking, 2, false)).toBe(true);
  for (const step of [3, 4, 5] as const) {
    expect(canOpenStep(bookingSteps, booking, step, false)).toBe(false);
    expect(nearestOpenStep(bookingSteps, booking, step, false)).toBe(2);
  }
  expect(nextOpenStep(bookingSteps, booking, 1, false)).toBe(2);
  expect(nextOpenStep(bookingSteps, booking, 2, false)).toBeNull();
  expect(nextStepIsBuilt(bookingSteps, 2, false)).toBe(false);
});

test("next dev shows the placeholders of steps that are not built", () => {
  expect(canOpenStep(bookingSteps, draft(), 4, true)).toBe(true);
  expect(nextStepIsBuilt(bookingSteps, 2, true)).toBe(true);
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
  expect(screenFor(bookingSteps, draft(), 4, false)).toEqual({ kind: "redirect", step: 2 });
  // Step 5 is built (part 3.7): a priced booking opens it from any step.
  expect(screenFor(bookingSteps, priced(), 1, false)).toEqual({ kind: "redirect", step: 5 });
  expect(screenFor(bookingSteps, priced(), 5, false)).toEqual({ kind: "step", step: 5 });
  expect(screenFor(bookingSteps, priced(), 1, true)).toEqual({ kind: "redirect", step: 5 });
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
