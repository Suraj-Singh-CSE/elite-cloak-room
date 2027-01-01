"use client";

import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";

/**
 * "−  1  +" of C2's add-ons (and C4's extra weeks): 32px round buttons, 12px apart. The value stays
 * between `min` and `max`; a button that would leave them is disabled.
 */
export function QuantityStepper({
  label,
  value,
  min = 0,
  max,
  onChange,
  addLabel,
  removeLabel,
  disabled = false,
}: {
  /** What is counted, for screen readers: "Cycle". */
  label: string;
  value: number;
  min?: number;
  max: number;
  onChange: (value: number) => void;
  addLabel: string;
  removeLabel: string;
  disabled?: boolean;
}) {
  const button =
    "flex size-8 shrink-0 cursor-pointer items-center justify-center rounded-full border-[1.5px] disabled:cursor-not-allowed";

  return (
    <div role="group" aria-label={label} className="flex shrink-0 items-center gap-3">
      <button
        type="button"
        aria-label={`${removeLabel}: ${label}`}
        disabled={disabled || value <= min}
        onClick={() => onChange(Math.max(min, value - 1))}
        className={cn(button, "border-line bg-white text-navy disabled:text-line")}
      >
        <Icon name="minus" size={16} />
      </button>
      <output aria-live="polite" className="w-4.5 text-center text-body leading-tight font-bold text-ink">
        {value}
      </output>
      <button
        type="button"
        aria-label={`${addLabel}: ${label}`}
        disabled={disabled || value >= max}
        onClick={() => onChange(Math.min(max, value + 1))}
        className={cn(button, "border-navy bg-navy text-white disabled:opacity-40")}
      >
        <Icon name="plus" size={16} />
      </button>
    </div>
  );
}

/** The 46 × 26px switch of C2 ("Packing service"). */
export function Switch({
  checked,
  onChange,
  label,
  describedBy,
  disabled = false,
}: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: string;
  describedBy?: string;
  disabled?: boolean;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      aria-describedby={describedBy}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={cn(
        "relative h-6.5 w-11.5 shrink-0 cursor-pointer rounded-full transition-colors disabled:cursor-not-allowed",
        checked ? "bg-navy" : "bg-line",
        disabled && "opacity-60",
      )}
    >
      <span
        aria-hidden="true"
        className={cn(
          "absolute top-0.75 left-0.75 size-5 rounded-full bg-white transition-transform",
          checked && "translate-x-5",
        )}
      />
    </button>
  );
}
