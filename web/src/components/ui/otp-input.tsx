"use client";

import { useId, useState, type ComponentProps, type SyntheticEvent } from "react";
import { cn } from "@/lib/cn";
import { fieldAria, FieldMessage } from "./field";

export type OtpInputProps = Omit<
  ComponentProps<"input">,
  "value" | "onChange" | "type" | "size" | "maxLength" | "children"
> & {
  /** Read by screen readers only; the text above the boxes explains the code. */
  label: string;
  /** The digits typed so far. */
  value: string;
  onChange: (digits: string) => void;
  /** Number of digits. Default: 6. */
  length?: number;
  error?: string;
};

/**
 * The boxes of a one-time code (D-B1 step 2, D-B5 5). It is one real text field, for screen
 * readers, password managers and the code that phones offer from an SMS
 * (`autocomplete="one-time-code"`), drawn as one box per digit. Pasting "482 719" or "482-719"
 * keeps the 6 digits; anything but digits is dropped.
 */
export function OtpInput({
  id: idProp,
  label,
  value,
  onChange,
  length = 6,
  error,
  disabled,
  className,
  onFocus,
  onBlur,
  onSelect,
  "aria-describedby": describedBy,
  ...props
}: OtpInputProps) {
  const generatedId = useId();
  const id = idProp ?? generatedId;
  const [focused, setFocused] = useState(false);
  const digits = value.slice(0, length);
  const activeIndex = Math.min(digits.length, length - 1);

  // Keeps the caret at the end, where the boxes show it, unless several digits are selected.
  function keepCaretAtEnd(event: SyntheticEvent<HTMLInputElement>) {
    const input = event.currentTarget;
    const end = input.value.length;
    if (input.selectionStart === input.selectionEnd && input.selectionStart !== end) {
      input.setSelectionRange(end, end);
    }
  }

  return (
    <div className={className}>
      <label htmlFor={id} className="sr-only">
        {label}
      </label>
      <div
        className={cn(
          "relative w-full max-w-105",
          // In the error state every box is red, so the focus is shown around them instead.
          error && "rounded-md outline-offset-4 outline-navy has-[input:focus-visible]:outline-2",
        )}
      >
        <input
          autoComplete="one-time-code"
          inputMode="numeric"
          pattern={`[0-9]{${length}}`}
          spellCheck={false}
          {...props}
          {...fieldAria(id, { error }, describedBy)}
          id={id}
          type="text"
          value={digits}
          disabled={disabled}
          onChange={(event) => onChange(event.target.value.replace(/\D/g, "").slice(0, length))}
          onFocus={(event) => {
            setFocused(true);
            keepCaretAtEnd(event);
            onFocus?.(event);
          }}
          onBlur={(event) => {
            setFocused(false);
            onBlur?.(event);
          }}
          onSelect={(event) => {
            keepCaretAtEnd(event);
            onSelect?.(event);
          }}
          // On top of the boxes, so a tap anywhere on them puts the caret in the field. Its own
          // text and caret are invisible; the boxes show them.
          className="absolute inset-0 z-10 size-full cursor-text bg-transparent text-body text-transparent caret-transparent outline-hidden selection:bg-transparent disabled:cursor-not-allowed"
        />
        <div aria-hidden="true" className="flex gap-2 sm:gap-3">
          {Array.from({ length }, (_, index) => {
            const digit = digits[index];
            const active = focused && index === activeIndex;
            return (
              <div
                key={index}
                className={cn(
                  "flex h-16 max-w-15 min-w-0 flex-1 items-center justify-center rounded-md border bg-white inset-ring-[0.5px] text-title-lg leading-tight font-bold text-ink",
                  disabled && "bg-page",
                  error
                    ? "border-error inset-ring-error"
                    : active
                      ? "border-navy inset-ring-navy"
                      : digit
                        ? "border-line-strong inset-ring-transparent"
                        : "border-line inset-ring-transparent",
                )}
              >
                {digit ??
                  (active && digits.length < length && (
                    <span className="h-6.5 w-0.5 bg-navy motion-safe:animate-pulse" />
                  ))}
              </div>
            );
          })}
        </div>
      </div>
      <FieldMessage id={id} error={error} />
    </div>
  );
}
