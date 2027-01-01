"use client";

import { useId, useState, type ReactNode } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { ButtonLink } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";
import type { CalculatorItemLabel, CalculatorText } from "@/content/pricing";
import { describeItems } from "./describe-items";
import { basicCounts, estimatePrice, type CalculatorRules } from "./estimate";

/** Highest count of one item in the calculator. A limit of the screen only, not a business rule. */
const maxPerItem = 20;

export type PriceCalculatorProps = {
  rules: CalculatorRules;
  text: CalculatorText;
  items: Readonly<Record<string, CalculatorItemLabel>>;
  /** Where "Book with …" goes. */
  bookHref: string;
};

function Counter({
  label,
  value,
  max,
  onChange,
  text,
}: {
  label: string;
  value: number;
  max: number;
  onChange: (value: number) => void;
  text: CalculatorText;
}) {
  const buttonClasses =
    "flex size-8.5 shrink-0 cursor-pointer items-center justify-center rounded-full border inset-ring-[0.5px] disabled:cursor-not-allowed";

  return (
    <div role="group" aria-label={label} className="flex shrink-0 items-center gap-3.5">
      <button
        type="button"
        aria-label={`${text.removeOne}: ${label}`}
        disabled={value <= 0}
        onClick={() => onChange(value - 1)}
        className={cn(
          buttonClasses,
          "border-line bg-white text-navy inset-ring-line disabled:text-line",
        )}
      >
        <Icon name="minus" size={16} />
      </button>
      <output aria-live="polite" className="w-5 text-center text-body-lg leading-tight font-bold">
        {value}
      </output>
      <button
        type="button"
        aria-label={`${text.addOne}: ${label}`}
        disabled={value >= max}
        onClick={() => onChange(value + 1)}
        className={cn(
          buttonClasses,
          "border-navy bg-navy text-white inset-ring-navy disabled:opacity-40",
        )}
      >
        <Icon name="plus" size={16} />
      </button>
    </div>
  );
}

function Row({
  title,
  hint,
  children,
  className,
}: {
  title: string;
  hint: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn("flex items-center justify-between gap-4", className)}>
      <div className="flex min-w-0 flex-col gap-0.5 leading-tight">
        <span className="text-body-md font-bold text-ink">{title}</span>
        {hint && <span className="text-label text-muted">{hint}</span>}
      </div>
      {children}
    </div>
  );
}

function SummaryLine({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-start justify-between gap-4 text-body-sm leading-tight">
      <dt className="text-on-navy">{label}</dt>
      <dd className="shrink-0 font-bold text-white">{value}</dd>
    </div>
  );
}

/**
 * "Price calculator": the visitor sets their items and options and sees an estimate. Display only:
 * the backend works out the real price at checkout.
 */
export function PriceCalculator({ rules, text, items, bookHref }: PriceCalculatorProps) {
  const [counts, setCounts] = useState(() => basicCounts(rules));
  const [sameDay, setSameDay] = useState(false);
  const [extraWeeks, setExtraWeeks] = useState(0);
  const [packing, setPacking] = useState(false);
  const ids = useId();

  const estimate = estimatePrice(rules, { counts, sameDay, extraWeeks, packing });
  const sameDayAvailable = rules.sameDayPaise !== null;
  const packingAvailable = rules.packingPaise !== null;
  const planName = estimate.plan ? text.planNames[estimate.plan] : null;

  const timingOptions = [
    { id: "free", label: text.timingFree, value: false, disabled: false },
    { id: "same-day", label: text.timingSameDay, value: true, disabled: !sameDayAvailable },
  ];

  return (
    <div className="flex flex-col gap-8 rounded-3xl bg-white p-5 shadow-card sm:p-8 lg:flex-row lg:items-start">
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <h3 className="text-lead leading-tight font-bold text-ink">{text.itemsTitle}</h3>
        <ul>
          {rules.items.map((item) => {
            const label = items[item.id];
            return (
              <li key={item.id} className="border-b border-divider py-3">
                <Row title={label?.name ?? item.name} hint={label?.hint}>
                  <Counter
                    label={label?.name ?? item.name}
                    value={counts[item.id] ?? 0}
                    max={maxPerItem}
                    text={text}
                    onChange={(value) => setCounts((current) => ({ ...current, [item.id]: value }))}
                  />
                </Row>
              </li>
            );
          })}
        </ul>

        <div className="flex flex-col gap-3 pt-4">
          <fieldset className="flex flex-col gap-3">
            <legend className="mb-3 text-body-md leading-tight font-bold text-ink">
              {text.timingTitle}
            </legend>
            <div className="flex gap-1 rounded-md bg-lavender-soft p-1">
              {timingOptions.map((option) => {
                const selected = sameDay === option.value;
                return (
                  <label
                    key={option.id}
                    className={cn(
                      "flex flex-1 items-center justify-center rounded-sm px-2 py-2.5 text-center text-body-sm leading-tight font-bold has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-navy",
                      selected ? "bg-white text-navy shadow-control" : "text-muted",
                      option.disabled ? "cursor-not-allowed opacity-60" : "cursor-pointer",
                    )}
                  >
                    <input
                      type="radio"
                      name={`${ids}-timing`}
                      className="sr-only"
                      checked={selected}
                      disabled={option.disabled}
                      aria-describedby={option.disabled ? `${ids}-same-day-note` : undefined}
                      onChange={() => setSameDay(option.value)}
                    />
                    {option.label}
                  </label>
                );
              })}
            </div>
            {!sameDayAvailable && (
              <p id={`${ids}-same-day-note`} className="text-label text-muted">
                {text.sameDayComingSoon}
              </p>
            )}
          </fieldset>

          <Row title={text.extraWeeksTitle} hint={text.extraWeeksHint} className="pt-2">
            <Counter
              label={text.extraWeeksTitle}
              value={extraWeeks}
              max={rules.maxExtraWeeks}
              text={text}
              onChange={setExtraWeeks}
            />
          </Row>

          <Row
            title={text.packingTitle}
            hint={
              <span id={`${ids}-packing-hint`}>
                {text.packingHint}
                {!packingAvailable && ` · ${text.comingSoon}`}
              </span>
            }
            className="pt-2"
          >
            <button
              type="button"
              role="switch"
              aria-checked={packing}
              aria-label={text.packingTitle}
              aria-describedby={`${ids}-packing-hint`}
              disabled={!packingAvailable}
              onClick={() => setPacking((on) => !on)}
              className={cn(
                "relative h-6.5 w-11.5 shrink-0 cursor-pointer rounded-full transition-colors disabled:cursor-not-allowed",
                packing ? "bg-navy" : "bg-line",
              )}
            >
              <span
                aria-hidden="true"
                className={cn(
                  "absolute top-0.5 left-0.5 size-5.5 rounded-full bg-white shadow-control transition-transform",
                  packing && "translate-x-5",
                )}
              />
            </button>
          </Row>
        </div>
      </div>

      <div className="flex w-full shrink-0 flex-col items-start gap-4 rounded-2xl bg-navy p-7 text-white lg:w-100">
        <h3 className="text-lead leading-tight font-bold">{text.estimateTitle}</h3>
        <div aria-live="polite" className="flex w-full flex-col items-start gap-4">
          {estimate.plan === null ? (
            <p className="text-body-sm text-on-navy">
              {estimate.reason === "no-items" ? text.noItems : text.needsCustom}
            </p>
          ) : (
            <>
              <p className="rounded-full bg-coral px-3 py-1.5 text-label leading-tight font-bold">
                {text.bestPlanPrefix}
                {planName}
              </p>
              <dl className="flex w-full flex-col gap-4">
                <SummaryLine
                  label={`${planName}${text.planLineSuffix}`}
                  value={formatRupees(estimate.planPaise)}
                />
                <SummaryLine
                  label={describeItems(estimate.included, items)}
                  value={text.included}
                />
                {estimate.extras.map((extra) => (
                  <SummaryLine
                    key={extra.id}
                    label={`${text.extraPrefix}: ${describeItems([extra], items)}`}
                    value={formatRupees(extra.paise)}
                  />
                ))}
                <SummaryLine
                  label={estimate.visitPaise > 0 ? text.visitSameDay : text.visitFree}
                  value={estimate.visitPaise > 0 ? formatRupees(estimate.visitPaise) : text.free}
                />
                <SummaryLine
                  label={text.extraWeeks}
                  value={formatRupees(estimate.extraWeeksPaise)}
                />
                {estimate.packingPaise > 0 && (
                  <SummaryLine label={text.packing} value={formatRupees(estimate.packingPaise)} />
                )}
              </dl>
              <div aria-hidden="true" className="h-px w-full bg-navy-line/50" />
              <p className="flex w-full items-center justify-between gap-4">
                <span className="text-body leading-tight font-bold">{text.total}</span>
                <span className="text-heading-lg leading-tight font-black">
                  {formatRupees(estimate.totalPaise)}
                </span>
              </p>
              {estimate.savingsPaise > 0 && (
                <p className="text-label leading-tight font-medium text-success-line">
                  {text.savingsPrefix}
                  {formatRupees(estimate.savingsPaise)}
                  {text.savingsSuffix}
                </p>
              )}
              <ButtonLink href={bookHref} variant="accent" fullWidth>
                {text.bookPrefix}
                {planName}
              </ButtonLink>
            </>
          )}
        </div>
        <p className="text-caption leading-tight text-on-navy-muted">{text.footnote}</p>
      </div>
    </div>
  );
}
