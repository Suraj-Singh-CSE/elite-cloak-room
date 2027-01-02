"use client";

import NextLink from "next/link";
import { useParams, usePathname } from "next/navigation";
import { Icon } from "@/components/ui/icon";
import type { DraftStep } from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { prefetchFor, routes } from "@/lib/routes";
import { useBookingSetup } from "./config-context";
import { confirmedSegment, parseStep, stepNumbers } from "./steps";

/**
 * The 5 steps of C1–C5: done steps are coral with a tick, the current one navy, the rest grey. Only
 * shows where the student is; they move with Continue and "Back".
 */
export function Stepper({ current }: { current: DraftStep | "done" }) {
  const { text } = useBookingSetup();

  return (
    <nav aria-label={text.stepperLabel}>
      <ol className="flex items-center gap-1.5 sm:gap-2.5">
        {stepNumbers.map((step) => {
          const done = current === "done" || step < current;
          const isCurrent = step === current;
          const label = text.steps[step];
          return (
            <li
              key={step}
              aria-current={isCurrent ? "step" : undefined}
              className="flex items-center gap-1.5 sm:gap-2.5"
            >
              {step > 1 && (
                <span
                  aria-hidden="true"
                  className={cn(
                    "h-0.5 w-3 rounded-full sm:w-9",
                    current === "done" || step <= current ? "bg-coral" : "bg-line",
                  )}
                />
              )}
              <span className="flex items-center gap-2">
                <span
                  aria-hidden="true"
                  className={cn(
                    "flex size-7 shrink-0 items-center justify-center rounded-full text-label leading-tight font-bold",
                    done && "bg-coral text-white",
                    isCurrent && "bg-navy text-white",
                    !done && !isCurrent && "border-[1.5px] border-line text-muted",
                  )}
                >
                  {done ? <Icon name="check" size={16} /> : step}
                </span>
                <span
                  className={cn(
                    "text-body-sm leading-tight",
                    isCurrent ? "font-bold text-navy" : "font-medium",
                    done && "text-ink",
                    !done && !isCurrent && "text-muted",
                    // Phones show the circles only; the current step's name stays readable.
                    !isCurrent && "sr-only md:not-sr-only",
                  )}
                >
                  {label}
                  <span className="sr-only">
                    {done ? `, ${text.completed}` : isCurrent ? `, ${text.current}` : ""}
                  </span>
                </span>
              </span>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

/**
 * "Checkout top bar" of C1–C6: the name, the stepper and "Need help? WhatsApp". The step comes from
 * the address (/book/<id>/<step>); on /book itself it is step 1, on the confirmation all are done.
 */
export function CheckoutHeader() {
  const { config, text } = useBookingSetup();
  const params = useParams<{ step?: string }>();
  // The confirmation (C6, /book/<id>/confirmed) shows every step done.
  const confirmed = usePathname()?.endsWith(`/${confirmedSegment}`) ?? false;
  const current = confirmed ? "done" : (parseStep(params?.step) ?? 1);
  const help = "rounded-full bg-success-soft px-3.5 py-2 text-body-sm leading-tight font-bold text-success";

  return (
    <header className="border-b border-line bg-white">
      <div className="mx-auto flex max-w-site flex-wrap items-center justify-between gap-x-6 gap-y-3 px-gutter py-5 lg:px-0">
        <NextLink
          href={routes.home}
          prefetch={prefetchFor(routes.home)}
          className="text-title leading-tight font-bold text-coral"
        >
          {text.brand}
        </NextLink>
        <div className="order-3 w-full lg:order-none lg:w-auto">
          <Stepper current={current} />
        </div>
        <div className="flex items-center gap-2.5">
          <span className="hidden text-body-sm leading-tight font-medium text-muted sm:inline">
            {text.needHelp}
          </span>
          {config.whatsappHref ? (
            <a href={config.whatsappHref} target="_blank" rel="noopener noreferrer" className={help}>
              {text.whatsapp}
            </a>
          ) : (
            // The number is not known yet: shown, but never as a link.
            <span className={help}>{text.whatsapp}</span>
          )}
        </div>
      </div>
    </header>
  );
}
