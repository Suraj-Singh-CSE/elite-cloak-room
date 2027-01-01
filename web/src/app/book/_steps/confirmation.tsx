"use client";

import { useEffect, useState } from "react";
import Image from "next/image";
import { useRouter } from "next/navigation";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Button, ButtonLink } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import type { BookingView } from "@/lib/api/booking-api";
import { routes } from "@/lib/routes";
import { useBookingFlow } from "../_flow/booking-flow-provider";
import { useBookingSetup } from "../_flow/config-context";
import { fill } from "../_flow/fill";
import { formatAddress, formatDayMonth, formatSlot, formatVisitDate } from "../_flow/format";
import { screenFor } from "../_flow/step-screen";
import { BookingSkeleton } from "../_flow/states";
import { bookingPath, confirmedPath, type ConfirmationDefinition } from "../_flow/steps";
import { calendarFile } from "./pay/calendar";

function SummaryRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex w-full flex-col gap-1 border-t border-divider py-3 sm:flex-row sm:items-start sm:justify-between sm:gap-6">
      <dt className="text-body-sm leading-tight font-medium text-muted">{label}</dt>
      <dd className="text-body-md leading-tight font-bold text-navy sm:text-right">{value}</dd>
    </div>
  );
}

function CopyReference({ reference }: { reference: string }) {
  const { text } = useBookingSetup();
  const [copied, setCopied] = useState(false);
  return (
    <>
      <button
        type="button"
        aria-label={text.pay.copy}
        onClick={() => {
          void navigator.clipboard?.writeText(reference).then(
            () => setCopied(true),
            () => undefined,
          );
        }}
        className="-m-2.5 flex size-10 cursor-pointer items-center justify-center rounded-full text-navy hover:bg-lavender-line/60"
      >
        <Icon name={copied ? "check" : "copy"} size={16} />
      </button>
      <span role="status" className="sr-only">
        {copied ? text.pay.copied : ""}
      </span>
    </>
  );
}

function storageLine(booking: BookingView, text: ReturnType<typeof useBookingSetup>["text"]) {
  const { pickup } = booking;
  const span =
    pickup && booking.includedUntil
      ? `${formatDayMonth(pickup.date)} – ${formatDayMonth(booking.includedUntil)}`
      : `${booking.storageDays} days`;
  const weeks =
    booking.extraWeeks > 0
      ? fill(booking.extraWeeks === 1 ? text.extraWeek : text.extraWeeks, {
          weeks: booking.extraWeeks,
        })
      : null;
  const visit = booking.return
    ? `${text.dropOff}: ${formatVisitDate(booking.return.date)} · ${formatSlot(booking.return.start, booking.return.end)}`
    : text.decideLater;
  return [span, weeks, visit].filter(Boolean).join(" · ");
}

/**
 * C6 · Booking confirmed (2248:238), for a booking the API says is paid (CONFIRMED and later):
 * the Booking ID with Copy, the pick-up, the storage, what was paid and how, and what happens next.
 * Not built yet: "Go to my dashboard" (Phase 4, "Back to home" instead until then), "Download
 * invoice" (Phase 4) and "Share your referral code" (`features.referral` is off).
 */
export function BookingConfirmed() {
  const { config, text } = useBookingSetup();
  const { booking } = useBookingFlow();
  const { pickup } = booking;
  const paid = booking.payment?.amountPaise ?? booking.totalPaise;
  const method = booking.payment?.method ? text.pay.methodNames[booking.payment.method] : null;
  const planLine = [
    text.summaryPlanLine,
    config.items
      .filter((item) => (booking.addOns[item.id] ?? 0) > 0)
      .map((item) => `${item.name} × ${booking.addOns[item.id]}`)
      .join(", "),
  ]
    .filter(Boolean)
    .join(" + ");
  const slot = pickup ? formatSlot(pickup.start, pickup.end) : "";

  // TODO(Phase 4): "Go to my dashboard" and "Download invoice" once the dashboard exists.
  return (
    <div className="mx-auto flex w-full max-w-190 flex-col gap-6 px-gutter pt-8 pb-20 lg:px-0 lg:pt-12">
      <section className="flex w-full flex-col items-center gap-4 rounded-2xl bg-white px-5 pt-10 pb-9 text-center shadow-card sm:px-7">
        <Image
          src="/illustrations/booking-confirmed.svg"
          alt=""
          width={72}
          height={72}
          unoptimized
          priority
        />
        <h1 className="text-heading-xs leading-tight font-bold text-ink sm:text-heading">
          {text.pay.confirmedTitle} <span aria-hidden="true">{text.pay.confirmedEmoji}</span>
        </h1>
        <p className="flex items-center gap-3 rounded-full bg-lavender-soft py-1.5 pr-3 pl-3.5 text-body-sm leading-tight font-bold text-navy">
          <span>
            {text.bookingReference}: <span className="whitespace-nowrap">{booking.reference}</span>
          </span>
          <CopyReference reference={booking.reference} />
        </p>
        <p className="text-body text-muted">{text.pay.confirmedText}</p>
      </section>

      <section
        aria-labelledby="confirmed-summary"
        className="flex w-full flex-col gap-4 rounded-2xl bg-white px-5 py-6 shadow-card sm:px-7"
      >
        <h2 id="confirmed-summary" className="text-lead leading-tight font-bold text-ink">
          {text.pay.summaryTitle}
        </h2>
        <dl className="w-full">
          {pickup && (
            <>
              <SummaryRow
                label={text.pay.summaryPickup}
                value={`${formatVisitDate(pickup.date)} · ${slot}`}
              />
              <SummaryRow
                label={text.pay.summaryAddress}
                value={formatAddress(pickup.address, config.locationName)}
              />
            </>
          )}
          <SummaryRow label={text.pay.summaryPlan} value={planLine} />
          <SummaryRow label={text.pay.summaryStorage} value={storageLine(booking, text)} />
          {paid !== null && (
            <SummaryRow
              label={text.pay.summaryPaid}
              value={[formatRupees(paid), method].filter(Boolean).join(" · ")}
            />
          )}
        </dl>
      </section>

      <section
        aria-labelledby="confirmed-next"
        className="flex w-full flex-col gap-4 rounded-2xl bg-white px-5 py-6 shadow-card sm:px-7"
      >
        <h2 id="confirmed-next" className="text-lead leading-tight font-bold text-ink">
          {text.pay.nextTitle}
        </h2>
        <ol className="flex flex-col gap-4">
          {text.pay.next.map((item, index) => (
            <li key={item.title} className="flex items-start gap-4">
              <span
                aria-hidden="true"
                className="flex size-8 shrink-0 items-center justify-center rounded-full bg-navy text-body-sm leading-tight font-bold text-white"
              >
                {index + 1}
              </span>
              <div className="flex flex-col gap-0.5 leading-tight">
                <p className="text-body font-bold text-ink">
                  {fill(item.title, { date: pickup ? formatDayMonth(pickup.date) : "" })}
                </p>
                <p className="text-body-sm text-muted">{fill(item.text, { slot })}</p>
              </div>
            </li>
          ))}
        </ol>
      </section>

      <div className="flex w-full flex-col gap-4 sm:flex-row">
        <ButtonLink href={routes.home} size="lg" className="min-h-13.5 flex-1">
          {text.pay.backHome}
        </ButtonLink>
        {pickup && (
          <Button
            variant="outline"
            size="lg"
            className="min-h-13.5 flex-1"
            onClick={() => {
              const { name, contents } = calendarFile(booking, {
                title: fill(text.pay.calendarTitle, { reference: booking.reference }),
                location: formatAddress(pickup.address, config.locationName),
              });
              const url = URL.createObjectURL(new Blob([contents], { type: "text/calendar" }));
              const link = document.createElement("a");
              link.href = url;
              link.download = name;
              link.click();
              setTimeout(() => URL.revokeObjectURL(url), 1000);
            }}
          >
            {text.pay.addToCalendar}
          </Button>
        )}
      </div>
    </div>
  );
}

/** A paid booking opened at a step's address (/book/<id>/<step>) goes to /book/<id>/confirmed. */
function ToConfirmation() {
  const router = useRouter();
  const { booking } = useBookingFlow();
  useEffect(() => {
    router.replace(confirmedPath(booking.id));
  }, [booking.id, router]);
  return <BookingSkeleton />;
}

/** /book/<id>/confirmed: C6 for a paid booking; any other booking goes to its step. */
export function ConfirmedRoute() {
  const router = useRouter();
  const { booking, registry } = useBookingFlow();
  const paid = screenFor(registry, booking, 5).kind === "confirmed";
  useEffect(() => {
    if (!paid) router.replace(bookingPath(booking.id, booking.draftStep ?? 1));
  }, [paid, booking.id, booking.draftStep, router]);
  return paid ? <BookingConfirmed /> : <BookingSkeleton />;
}

/**
 * C6 · Booking confirmed, part 3.7. It has its own address, /book/<id>/confirmed (the checkout top
 * bar shows every step done there); a paid booking opened at a step's address is sent there.
 */
export const confirmation: ConfirmationDefinition = {
  built: true,
  Component: ToConfirmation,
};
