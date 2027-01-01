import type { ComponentType, ReactNode } from "react";
import type { BookingView, DraftStep } from "@/lib/api/booking-api";

/*
 * The step registry's types and rules. The registry itself is app/book/_steps/index.ts: one entry per
 * step of C1–C5, each from its own file. Parts 3.6 and 3.7 replace the placeholder files of steps
 * 3–5 and the confirmation; nothing else in the flow needs to change. See web/README.md, "Booking
 * flow".
 */

export const stepNumbers = [1, 2, 3, 4, 5] as const satisfies readonly DraftStep[];
export const lastStep: DraftStep = 5;

/** What a step's main column gets. The booking itself comes from `useBookingFlow()`. */
export type StepProps = { step: DraftStep };

export type StepDefinition = {
  step: DraftStep;
  /**
   * false: not built yet. Such a step is never shown in a production build: the step before it keeps
   * its Continue disabled with a note, and its address leads back. `next dev` shows a placeholder.
   */
  built: boolean;
  /** The main column (left of the summary card at 1440px). */
  Component: ComponentType<StepProps>;
  /**
   * Whether the booking has what this step asks for, so the student may go on to the next step. Also
   * decides which steps may be opened by address: a step opens only when every step before it can
   * continue. Leave it out when the step asks for nothing (C1, C2).
   */
  canContinue?: (booking: BookingView) => boolean;
  /**
   * Replaces the "Your booking" summary card on the right, such as C5's "Price details" with "Pay".
   * Without it the shell shows `BookingSummary` with its Continue button.
   */
  Aside?: ComponentType<StepProps>;
  /**
   * Wraps the step's column and its `Aside` together, for state they share (C5: the terms box is in
   * the column, "Pay" in the card). Leave it out when they share nothing.
   */
  Provider?: ComponentType<StepProps & { children: ReactNode }>;
};

/** The confirmation after payment (C6), built in part 3.7. */
export type ConfirmationDefinition = {
  built: boolean;
  Component: ComponentType;
};

export type StepRegistry = {
  steps: readonly StepDefinition[];
  confirmation: ConfirmationDefinition;
};

/** `next dev` shows the placeholders of steps that are not built; tests and production do not. */
export const showUnbuiltSteps = process.env.NODE_ENV === "development";

export function definitionOf(registry: StepRegistry, step: DraftStep): StepDefinition {
  const definition = registry.steps.find((entry) => entry.step === step);
  if (!definition) throw new Error(`The step registry has no step ${step}`);
  return definition;
}

function isOpen(definition: StepDefinition, showUnbuilt: boolean): boolean {
  return definition.built || showUnbuilt;
}

/** The step of an address such as /book/…/2, or null for anything else. */
export function parseStep(value: unknown): DraftStep | null {
  if (typeof value !== "string" || !/^[1-5]$/.test(value)) return null;
  return Number(value) as DraftStep;
}

/**
 * Whether a draft may show `step`: the step is built (or `next dev` shows placeholders) and every step
 * before it can continue.
 */
export function canOpenStep(
  registry: StepRegistry,
  booking: BookingView,
  step: DraftStep,
  showUnbuilt = showUnbuiltSteps,
): boolean {
  for (const definition of registry.steps) {
    if (definition.step === step) return isOpen(definition, showUnbuilt);
    if (!isOpen(definition, showUnbuilt)) return false;
    if (definition.canContinue && !definition.canContinue(booking)) return false;
  }
  return false;
}

/** The furthest step up to `wanted` that may be shown; step 1 always may. */
export function nearestOpenStep(
  registry: StepRegistry,
  booking: BookingView,
  wanted: DraftStep,
  showUnbuilt = showUnbuiltSteps,
): DraftStep {
  for (let step = wanted; step > 1; step -= 1) {
    if (canOpenStep(registry, booking, step as DraftStep, showUnbuilt)) return step as DraftStep;
  }
  return 1;
}

/** The step after `step`, if there is one and it may be opened. */
export function nextOpenStep(
  registry: StepRegistry,
  booking: BookingView,
  step: DraftStep,
  showUnbuilt = showUnbuiltSteps,
): DraftStep | null {
  if (step >= lastStep) return null;
  const next = (step + 1) as DraftStep;
  return canOpenStep(registry, booking, next, showUnbuilt) ? next : null;
}

/** Whether the step after `step` exists in this build at all (it may still need choices first). */
export function nextStepIsBuilt(
  registry: StepRegistry,
  step: DraftStep,
  showUnbuilt = showUnbuiltSteps,
): boolean {
  if (step >= lastStep) return false;
  return isOpen(definitionOf(registry, (step + 1) as DraftStep), showUnbuilt);
}

/** Bookings that can still be changed in the steps. The others get a read-only view. */
export function isEditable(booking: BookingView): boolean {
  return booking.status === "DRAFT";
}

export function bookingPath(bookingId: string, step?: DraftStep): string {
  return step === undefined ? `/book/${bookingId}` : `/book/${bookingId}/${step}`;
}

/** The last part of the confirmation's address, /book/<id>/confirmed (C6, part 3.7). */
export const confirmedSegment = "confirmed";

export function confirmedPath(bookingId: string): string {
  return `/book/${bookingId}/${confirmedSegment}`;
}
