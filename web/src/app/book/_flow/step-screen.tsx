"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Banner } from "@/components/ui/banner";
import { Button, ButtonLink } from "@/components/ui/button";
import type { BookingView, DraftStep } from "@/lib/api/booking-api";
import { routes } from "@/lib/routes";
import { useBookingFlow } from "./booking-flow-provider";
import { BookingSummary, SummaryCard, SummaryContent } from "./booking-summary";
import { useBookingSetup } from "./config-context";
import { BookingSkeleton, StateCard } from "./states";
import { FlowBody } from "./step-layout";
import {
  bookingPath,
  canOpenStep,
  definitionOf,
  lastStep,
  nearestOpenStep,
  nextStepIsBuilt,
  showUnbuiltSteps,
  type StepRegistry,
} from "./steps";
import { bookingSummary } from "./summary";

type Screen =
  | { kind: "step"; step: DraftStep }
  | { kind: "redirect"; step: DraftStep }
  | { kind: "awaiting-payment" }
  | { kind: "confirmed" }
  | { kind: "closed" };

const paidStatuses: ReadonlySet<BookingView["status"]> = new Set([
  "CONFIRMED",
  "PICKED_UP",
  "IN_STORAGE",
  "OUT_FOR_DELIVERY",
  "DELIVERED",
]);

/**
 * What the address /book/<id>/<step> shows for this booking: a draft shows the step if it may be
 * opened (built, and every step before it can continue), otherwise it goes to the nearest one; a
 * booking that waits for payment shows step 5, or an earlier step that may be opened (unless a
 * payment is on its way); a paid one shows the confirmation
 * once it is built; a cancelled or expired one says so. Until 3.6 and 3.7, the others show a
 * read-only summary.
 */
export function screenFor(
  registry: StepRegistry,
  booking: BookingView,
  step: DraftStep,
  showUnbuilt = showUnbuiltSteps,
): Screen {
  if (booking.status === "DRAFT") {
    if (canOpenStep(registry, booking, step, showUnbuilt)) return { kind: "step", step };
    return { kind: "redirect", step: nearestOpenStep(registry, booking, step, showUnbuilt) };
  }
  if (booking.status === "AWAITING_PAYMENT") {
    const pay = definitionOf(registry, lastStep);
    if (!pay.built && !showUnbuilt) return { kind: "awaiting-payment" };
    // Its earlier steps open by address too (C5's Edit): a change there moves the booking back to
    // DRAFT on the server, which releases its price and places. Not while a payment is on its way.
    const paying = booking.payment?.status === "AUTHORIZED" || booking.payment?.status === "CAPTURED";
    if (step !== lastStep && !paying && canOpenStep(registry, booking, step, showUnbuilt)) {
      return { kind: "step", step };
    }
    return step === lastStep ? { kind: "step", step } : { kind: "redirect", step: lastStep };
  }
  if (paidStatuses.has(booking.status)) return { kind: "confirmed" };
  return { kind: "closed" };
}

/**
 * Continue of the summary card: disabled while the step lacks something or the next step is not built.
 * `label` replaces "Continue", as C4's "Continue to review".
 */
export function ContinueButton({ step, label }: { step: DraftStep; label?: string }) {
  const { text } = useBookingSetup();
  const { booking, registry, saving, continueFrom } = useBookingFlow();
  const [busy, setBusy] = useState(false);
  const { canContinue } = definitionOf(registry, step);
  const nextBuilt = nextStepIsBuilt(registry, step);
  const ready = !canContinue || canContinue(booking);

  return (
    <div className="flex w-full flex-col gap-2">
      <Button
        fullWidth
        disabled={!nextBuilt || !ready}
        loading={busy}
        aria-describedby={!nextBuilt ? "continue-note" : undefined}
        onClick={async () => {
          setBusy(true);
          try {
            await continueFrom(step);
          } finally {
            setBusy(false);
          }
        }}
      >
        {label ?? text.continue}
      </Button>
      {!nextBuilt && (
        <p id="continue-note" className="text-label text-muted">
          {text.nextStepComingSoon}
        </p>
      )}
      {/* Announced with the button, so a slow save is not mistaken for a dead button. */}
      <span className="sr-only" aria-live="polite">
        {saving ? text.saving : ""}
      </span>
    </div>
  );
}

function ChangedNotice() {
  const { text } = useBookingSetup();
  const { notice, dismissNotice } = useBookingFlow();
  if (notice !== "booking-changed") return null;
  return (
    <Banner tone="info" className="flex items-start justify-between gap-4">
      <span>{text.bookingChanged}</span>
      <button
        type="button"
        onClick={dismissNotice}
        className="shrink-0 cursor-pointer font-bold underline underline-offset-2"
      >
        {text.dismiss}
      </button>
    </Banner>
  );
}

function ReadOnlyView({ screen }: { screen: Exclude<Screen, { kind: "step" | "redirect" }> }) {
  const { config, text } = useBookingSetup();
  const { booking, preview } = useBookingFlow();
  const model = bookingSummary(booking, preview, config, text);
  const reference = `${text.bookingReference}: ${booking.reference}`;

  const card =
    screen.kind === "awaiting-payment" ? (
      <StateCard icon="clock" title={text.waitingTitle}>
        <p>{text.waitingText}</p>
        <p className="font-bold text-navy">{reference}</p>
      </StateCard>
    ) : screen.kind === "confirmed" ? (
      <StateCard icon="circle-check" tone="success" title={text.confirmedTitle}>
        <p>{text.confirmedText}</p>
        <p className="font-bold text-navy">{reference}</p>
      </StateCard>
    ) : (
      <StateCard
        icon="circle-x"
        title={booking.status === "EXPIRED" ? text.closedTitle.EXPIRED : text.closedTitle.CANCELLED}
        actions={
          <ButtonLink href={routes.book} size="md">
            {text.startNewBooking}
          </ButtonLink>
        }
      >
        <p>{text.closedText}</p>
        <p className="font-bold text-navy">{reference}</p>
      </StateCard>
    );

  return (
    <FlowBody
      aside={
        <SummaryCard title={text.summaryTitle}>
          <SummaryContent model={model} />
        </SummaryCard>
      }
    >
      {card}
    </FlowBody>
  );
}

/** The screen of /book/<id>/<step>: the step from the registry with its card, or a state. */
export function StepScreen({ step }: { step: DraftStep }) {
  const router = useRouter();
  const { booking, registry } = useBookingFlow();
  const { text } = useBookingSetup();
  const screen = screenFor(registry, booking, step);
  const redirectTo = screen.kind === "redirect" ? screen.step : null;

  useEffect(() => {
    if (redirectTo !== null) router.replace(bookingPath(booking.id, redirectTo));
  }, [booking.id, redirectTo, router]);

  // The title follows the step; the layout's metadata gives the rest.
  useEffect(() => {
    document.title = `${text.steps[step]} · ${text.summaryTitle} | ${text.brand}`;
  }, [step, text]);

  if (screen.kind === "redirect") return <BookingSkeleton />;
  if (screen.kind !== "step") {
    if (screen.kind === "confirmed" && registry.confirmation.built) {
      const Confirmation = registry.confirmation.Component;
      return <Confirmation />;
    }
    return <ReadOnlyView screen={screen} />;
  }

  const { Component, Aside, Provider } = definitionOf(registry, screen.step);
  const body = (
    <FlowBody
      aside={
        Aside ? (
          <Aside step={screen.step} />
        ) : (
          <BookingSummary action={<ContinueButton step={screen.step} />} />
        )
      }
    >
      <ChangedNotice />
      <Component step={screen.step} />
    </FlowBody>
  );
  return Provider ? <Provider step={screen.step}>{body}</Provider> : body;
}
