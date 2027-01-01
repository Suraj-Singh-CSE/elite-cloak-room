"use client";

import { useEffect, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { bookingSteps } from "../_steps";
import { BookingFlowProvider, useBookingFlow } from "./booking-flow-provider";
import { BookingSkeleton } from "./states";
import { StepScreen } from "./step-screen";
import { bookingPath, parseStep } from "./steps";

/** The provider of /book/<id>/…, with the step registry of app/book/_steps. */
export function BookingFlowRoute({ bookingId, children }: { bookingId: string; children: ReactNode }) {
  return (
    <BookingFlowProvider bookingId={bookingId} registry={bookingSteps}>
      {children}
    </BookingFlowProvider>
  );
}

/** /book/<id>: opens the step the draft was left at. */
export function OpenSavedStep() {
  const router = useRouter();
  const { booking } = useBookingFlow();
  useEffect(() => {
    router.replace(bookingPath(booking.id, booking.draftStep ?? 1));
  }, [booking.id, booking.draftStep, router]);
  return <BookingSkeleton />;
}

/** /book/<id>/<step>; any other last part of the address goes to the saved step. */
export function StepRoute({ step }: { step: string }) {
  const router = useRouter();
  const { booking } = useBookingFlow();
  const parsed = parseStep(step);
  useEffect(() => {
    if (parsed === null) router.replace(bookingPath(booking.id, booking.draftStep ?? 1));
  }, [parsed, booking.id, booking.draftStep, router]);
  if (parsed === null) return <BookingSkeleton />;
  return <StepScreen step={parsed} />;
}
