"use client";

import { useId } from "react";
import NextLink from "next/link";
import { useAuth } from "@/components/auth/auth-provider";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Icon } from "@/components/ui/icon";
import { messageForError } from "@/content/auth-errors";
import type { DraftStep } from "@/lib/api/booking-api";
import { routes } from "@/lib/routes";
import { useBookingFlow } from "../../_flow/booking-flow-provider";
import { useBookingSetup } from "../../_flow/config-context";
import { fill } from "../../_flow/fill";
import { StateCard } from "../../_flow/states";
import { StepCard, StepHeading } from "../../_flow/step-layout";
import type { StepProps } from "../../_flow/steps";
import { bookingSummary } from "../../_flow/summary";
import { usePay } from "./pay-context";
import { PaymentDialogs } from "./payment-dialogs";

type ReviewRow = { id: string; label: string; value: string; step?: DraftStep };

function useReviewRows(): ReviewRow[] {
  const { config, text } = useBookingSetup();
  const { booking } = useBookingFlow();
  const { user } = useAuth();
  const model = bookingSummary(booking, null, config, text);
  const value = (id: string) => model.rows.find((row) => row.id === id)?.value ?? null;
  const addOns = value("add-ons");
  const rows: ReviewRow[] = [
    { id: "plan", label: text.pay.rowPlan, value: value("plan") ?? text.summaryEmpty, step: 1 },
    {
      id: "items",
      label: text.pay.rowItems,
      value: [value("items"), addOns].filter(Boolean).join(" + "),
      step: 2,
    },
    {
      id: "pickup",
      label: text.pay.rowPickup,
      value: value("pickup") ?? text.summaryEmpty,
      step: 3,
    },
    {
      id: "storage",
      label: text.pay.rowStorage,
      value: value("storage") ?? text.summaryEmpty,
      step: 4,
    },
  ];
  if (booking.customerNote) {
    rows.push({ id: "note", label: text.pay.rowNote, value: booking.customerNote, step: 2 });
  }
  if (user) {
    // Changed on the profile page (Phase 4), not in the flow: no Edit.
    rows.push({
      id: "contact",
      label: text.pay.rowContact,
      value: `${user.fullName} · ${user.phoneMasked}`,
    });
  }
  return rows;
}

/** "Sorry, this slot just got full" and the other reasons the API would not price the booking. */
function QuoteProblem() {
  const { text } = useBookingSetup();
  const { quote, requote, edit, canEdit } = usePay();
  if (quote.kind !== "failed") return null;
  const { error } = quote;
  const slot = error.reason?.startsWith("slot-") ?? false;
  const back: DraftStep | null = slot
    ? error.visit === "RETURN"
      ? 4
      : 3
    : error.reason === "pickup-required"
      ? 3
      : null;

  return (
    <StateCard
      icon="circle-alert"
      tone="error"
      title={text.pay.notPricedTitle}
      headingLevel="h2"
      actions={
        back !== null && canEdit(back) ? (
          <Button size="md" onClick={() => void edit(back)}>
            {slot ? text.pay.chooseSlot : text.pay.choosePickup}
          </Button>
        ) : back === null ? (
          <Button size="md" onClick={() => void requote()}>
            {text.pay.tryAgain}
          </Button>
        ) : undefined
      }
    >
      <p role="alert">{messageForError(error)}</p>
    </StateCard>
  );
}

function TermsLabel() {
  const { text } = useBookingSetup();
  const link = "font-bold text-coral underline-offset-2 hover:underline";
  // In a new tab, so the booking stays open.
  const props = { target: "_blank", rel: "noopener noreferrer", className: link } as const;
  return (
    <>
      {text.pay.termsBefore}
      <NextLink href={routes.terms} {...props}>
        {text.pay.termsLink}
      </NextLink>
      {text.pay.termsMiddle}
      <NextLink href={routes.refundPolicy} {...props}>
        {text.pay.refundLink}
      </NextLink>
      {text.pay.termsAfterRefund}
      <NextLink href={routes.itemsWeCantStore} {...props}>
        {text.pay.itemsLink}
      </NextLink>
      {text.pay.termsEnd}
    </>
  );
}

/**
 * C5 · Step 5 · Review & pay (2248:30), the column: the booking's details with Edit, how payment
 * works, the terms, and "Back". The price and Pay are in the card (`PayAside`); the payment states
 * of C9 are pop-ups over the page (`PaymentDialogs`).
 */
export function PayStep({ step }: StepProps) {
  const { text } = useBookingSetup();
  const { termsAccepted, setTermsAccepted, termsMissing, edit, canEdit, phase } = usePay();
  const rows = useReviewRows();
  const ids = useId();
  const locked =
    phase.kind !== "idle" &&
    phase.kind !== "unavailable" &&
    phase.kind !== "cancelled" &&
    phase.kind !== "failed";

  return (
    <>
      <StepHeading
        eyebrow={fill(text.stepOf, { step, total: 5 })}
        title={text.pay.title}
        lead={text.pay.lead}
      />

      <QuoteProblem />

      <StepCard aria-labelledby={`${ids}-details`} className="gap-4">
        <div className="flex flex-col gap-1">
          <h2 id={`${ids}-details`} className="text-lead leading-tight font-bold text-ink">
            {text.pay.detailsTitle}
          </h2>
          <p id={`${ids}-edit-note`} className="text-label text-muted">
            {text.pay.editNote}
          </p>
        </div>
        <dl className="w-full">
          {rows.map((row) => (
            <div
              key={row.id}
              className="flex w-full flex-col gap-1 border-t border-divider py-3.5 sm:flex-row sm:items-start sm:gap-4"
            >
              <dt className="text-body-sm leading-tight font-medium text-muted sm:w-37.5 sm:shrink-0">
                {row.label}
              </dt>
              <dd className="flex min-w-0 flex-1 items-start justify-between gap-4">
                <span className="min-w-0 text-body-md font-bold break-words text-navy">
                  {row.value}
                </span>
                {row.step !== undefined && canEdit(row.step) && (
                  <button
                    type="button"
                    disabled={locked}
                    aria-label={fill(text.pay.editLabel, { section: row.label })}
                    aria-describedby={`${ids}-edit-note`}
                    onClick={() => void edit(row.step!)}
                    className="-my-3 shrink-0 cursor-pointer py-3 text-body-sm leading-tight font-bold text-coral hover:underline disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {text.pay.edit}
                  </button>
                )}
              </dd>
            </div>
          ))}
        </dl>
      </StepCard>

      <StepCard aria-labelledby={`${ids}-method`} className="gap-4">
        <div className="flex flex-col gap-1">
          <h2 id={`${ids}-method`} className="text-lead leading-tight font-bold text-ink">
            {text.pay.methodTitle}
          </h2>
          <p className="text-label text-muted">{text.pay.methodLead}</p>
        </div>
        <ul className="flex w-full flex-col gap-3">
          {text.pay.methods.map((method) => (
            <li
              key={method.name}
              className="flex w-full flex-col gap-0.5 rounded-lg border border-line bg-white px-5 py-4 leading-tight"
            >
              <span className="text-body font-bold text-ink">{method.name}</span>
              <span className="text-label text-muted">{method.hint}</span>
            </li>
          ))}
        </ul>
        <p className="flex items-center gap-2 text-label leading-tight font-medium text-success">
          <Icon name="lock" size={16} />
          {text.pay.securedBy}
        </p>
      </StepCard>

      <Checkbox
        id="pay-terms"
        size="md"
        checked={termsAccepted}
        onChange={(event) => setTermsAccepted(event.target.checked)}
        label={<TermsLabel />}
        error={termsMissing ? text.pay.termsRequired : undefined}
      />

      {canEdit(4) && (
        <button
          type="button"
          disabled={locked}
          onClick={() => void edit(4)}
          className="cursor-pointer rounded-xs text-body-md leading-tight font-bold text-muted hover:underline disabled:cursor-not-allowed"
        >
          {text.pay.back}
        </button>
      )}

      <PaymentDialogs />
    </>
  );
}
