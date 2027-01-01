"use client";

import type { ReactNode } from "react";
import Image from "next/image";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Button } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { Modal } from "@/components/ui/modal";
import { useBookingFlow } from "../../_flow/booking-flow-provider";
import { useBookingSetup } from "../../_flow/config-context";
import { fill } from "../../_flow/fill";
import { usePay } from "./pay-context";

const titleId = "payment-state-title";
const textId = "payment-state-text";

/** The ring of C9's "Payment processing": a lavender track with a navy arc, turning. */
function ProcessingRing() {
  return (
    <svg
      viewBox="0 0 64 64"
      fill="none"
      strokeWidth="6"
      strokeLinecap="round"
      aria-hidden="true"
      className="size-16 animate-spin motion-reduce:animate-none"
    >
      <circle cx="32" cy="32" r="26" className="stroke-lavender-soft" />
      <path d="M32 6a26 26 0 0 1 26 26" className="stroke-navy" />
    </svg>
  );
}

function StateMark({ tone }: { tone: "error" | "lavender" }) {
  if (tone === "error") {
    // The mark of C9's "Payment failed", exported from Figma.
    return (
      <Image src="/illustrations/payment-failed.svg" alt="" width={64} height={64} unoptimized />
    );
  }
  return (
    <span
      aria-hidden="true"
      className="flex size-16 items-center justify-center rounded-full bg-lavender-soft text-navy"
    >
      <Icon name="clock" size={28} />
    </span>
  );
}

function StateBody({
  mark,
  title,
  children,
  actions,
}: {
  mark: ReactNode;
  title: string;
  children: ReactNode;
  actions?: ReactNode;
}) {
  return (
    <div className="flex flex-col items-center gap-3.5 px-6 pt-8 pb-7 text-center sm:px-8">
      {mark}
      <h2 id={titleId} className="text-title leading-tight font-bold text-ink">
        {title}
      </h2>
      <div id={textId} className="flex flex-col items-center gap-3.5 text-body-md text-muted">
        {children}
      </div>
      {actions}
    </div>
  );
}

/**
 * The payment states of C9 (2251:28) as pop-ups over step 5: "Confirming your payment…" (no way
 * to close it while the API is read), "We're still waiting", "Payment didn't go through" and
 * "Payment cancelled". None of them shows Razorpay's own text.
 */
export function PaymentDialogs() {
  const { config, text } = useBookingSetup();
  const { booking } = useBookingFlow();
  const { phase, pay, dismiss, checkAgain } = usePay();
  const open =
    phase.kind === "confirming" ||
    phase.kind === "waiting" ||
    phase.kind === "failed" ||
    phase.kind === "cancelled";
  const amount = formatRupees(booking.payment?.amountPaise ?? booking.totalPaise ?? 0);
  const method = booking.payment?.method ? text.pay.methodNames[booking.payment.method] : null;
  const help = config.whatsappHref && (
    <a
      href={config.whatsappHref}
      target="_blank"
      rel="noopener noreferrer"
      className="flex items-center gap-2 text-body-sm leading-tight font-bold text-success hover:underline"
    >
      <Icon name="message" size={16} />
      {text.pay.stillStuck}
    </a>
  );

  let body: ReactNode = null;
  if (phase.kind === "confirming") {
    body = (
      <StateBody mark={<ProcessingRing />} title={text.pay.processingTitle}>
        <p>{text.pay.processingText}</p>
        <p className="rounded-full bg-lavender-soft px-3.5 py-2 text-label leading-tight font-bold text-navy">
          {method
            ? fill(text.pay.processingChipMethod, { amount, method, reference: booking.reference })
            : fill(text.pay.processingChip, { amount, reference: booking.reference })}
        </p>
        <span role="status" className="sr-only">
          {text.pay.processingTitle}
        </span>
      </StateBody>
    );
  } else if (phase.kind === "waiting") {
    body = (
      <StateBody
        mark={<StateMark tone="lavender" />}
        title={text.pay.waitingTitle}
        actions={
          <div className="flex w-full flex-col gap-3 pt-1">
            <Button variant="accent" fullWidth size="md" data-autofocus onClick={checkAgain}>
              {text.pay.checkAgain}
            </Button>
            {help}
          </div>
        }
      >
        <p>{text.pay.waitingText}</p>
        <p className="rounded-full bg-lavender-soft px-3.5 py-2 text-label leading-tight font-bold text-navy">
          {fill(text.pay.processingChip, { amount, reference: booking.reference })}
        </p>
      </StateBody>
    );
  } else if (phase.kind === "failed" || phase.kind === "cancelled") {
    const failed = phase.kind === "failed";
    body = (
      <StateBody
        mark={failed ? <StateMark tone="error" /> : <StateMark tone="lavender" />}
        title={failed ? text.pay.failedTitle : text.pay.cancelledTitle}
        actions={
          <div className="flex w-full flex-col items-center gap-3.5 pt-1">
            <div className="flex w-full flex-col gap-3 sm:flex-row">
              <Button
                variant="accent"
                size="md"
                className="flex-1"
                data-autofocus
                onClick={() => void pay()}
              >
                {text.pay.tryAgain}
              </Button>
              {/* Razorpay's window lets the student choose the method, so both open it again. */}
              <Button
                variant="outline"
                size="md"
                className="flex-1"
                onClick={failed ? () => void pay() : dismiss}
              >
                {failed ? text.pay.changeMethod : text.pay.close}
              </Button>
            </div>
            {failed && help}
          </div>
        }
      >
        {failed && <p className="font-bold text-ink">{text.pay.failedReasons[phase.category]}</p>}
        <p>{failed ? text.pay.failedText : text.pay.cancelledText}</p>
      </StateBody>
    );
  }

  const closable = phase.kind !== "confirming";
  return (
    <Modal
      open={open}
      onClose={closable ? dismiss : () => undefined}
      busy={!closable}
      labelledBy={titleId}
      describedBy={textId}
      className="max-w-115 rounded-2xl shadow-popup"
    >
      {body}
    </Modal>
  );
}
