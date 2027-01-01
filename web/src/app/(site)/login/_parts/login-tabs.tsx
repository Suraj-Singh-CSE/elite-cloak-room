"use client";

import { useId, useRef, type KeyboardEvent, type ReactNode } from "react";
import { StepHeading } from "@/components/auth/form-parts";
import { loginText } from "@/content/login";
import { cn } from "@/lib/cn";

export type LoginTab = "password" | "otp";

const tabs: { id: LoginTab; label: string }[] = [
  { id: "password", label: loginText.passwordTab },
  { id: "otp", label: loginText.otpTab },
];

/**
 * "Welcome back", the line under it and the Password / OTP switch of D-B2 (2215:491), as tabs:
 * the arrow keys move between them, and the form below is their panel.
 */
export function LoginTabs({
  tab,
  onChange,
  subtitle,
  focusHeading,
  children,
}: {
  tab: LoginTab;
  onChange: (tab: LoginTab) => void;
  subtitle: string;
  /** True when this replaces "Enter the code", whose focus would otherwise be lost. */
  focusHeading: boolean;
  children: ReactNode;
}) {
  const baseId = useId();
  const buttons = useRef<Record<LoginTab, HTMLButtonElement | null>>({
    password: null,
    otp: null,
  });

  function onKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    const index = tabs.findIndex(({ id }) => id === tab);
    let nextIndex: number | undefined;
    if (event.key === "ArrowRight") nextIndex = (index + 1) % tabs.length;
    if (event.key === "ArrowLeft")
      nextIndex = (index - 1 + tabs.length) % tabs.length;
    if (event.key === "Home") nextIndex = 0;
    if (event.key === "End") nextIndex = tabs.length - 1;
    if (nextIndex === undefined) return;
    event.preventDefault();
    const next = tabs[nextIndex]!.id;
    onChange(next);
    buttons.current[next]?.focus();
  }

  return (
    <>
      {/* The heading takes the focus when coming back from "Enter the code". */}
      <StepHeading title={loginText.title} focusOnShow={focusHeading}>
        <p>{subtitle}</p>
      </StepHeading>
      <div
        role="tablist"
        aria-label={loginText.tabsLabel}
        className="flex gap-1 rounded-md bg-lavender-soft p-1"
      >
        {tabs.map(({ id, label }) => {
          const selected = id === tab;
          return (
            <button
              key={id}
              ref={(element) => {
                buttons.current[id] = element;
              }}
              type="button"
              role="tab"
              id={`${baseId}-${id}-tab`}
              aria-selected={selected}
              aria-controls={`${baseId}-panel`}
              tabIndex={selected ? 0 : -1}
              onClick={() => onChange(id)}
              onKeyDown={onKeyDown}
              className={cn(
                "flex-1 cursor-pointer rounded-[9px] py-2.5 text-body-sm leading-tight font-bold transition-colors focus-visible:outline-offset-0",
                selected
                  ? "bg-white text-navy shadow-control"
                  : "text-muted hover:text-navy",
              )}
            >
              {label}
            </button>
          );
        })}
      </div>
      <div
        role="tabpanel"
        id={`${baseId}-panel`}
        aria-labelledby={`${baseId}-${tab}-tab`}
      >
        {children}
      </div>
    </>
  );
}
