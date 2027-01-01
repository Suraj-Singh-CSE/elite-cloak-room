"use client";

import { useId } from "react";
import { Link } from "@/components/ui/link";
import { cn } from "@/lib/cn";
import { routes } from "@/lib/routes";
import { useBookingSetup } from "../_flow/config-context";
import { fill } from "../_flow/fill";
import { StepHeading } from "../_flow/step-layout";
import type { StepDefinition, StepProps } from "../_flow/steps";

type PlanOption = {
  id: "basic" | "group" | "custom";
  name: string;
  badge: string;
  tagline: string;
  chips: string[];
  price: string;
  unit: string;
  available: boolean;
};

/** The small tags of C1's plans: 11px bold, 3px × 10px inside. */
function Tag({ tone, children }: { tone: "coral" | "lavender" | "neutral"; children: string }) {
  return (
    <span
      className={cn(
        "rounded-full px-2.5 py-0.75 text-tiny leading-tight font-bold whitespace-nowrap",
        tone === "coral" && "bg-coral text-white",
        tone === "lavender" && "bg-lavender-soft text-navy",
        tone === "neutral" && "bg-divider text-muted",
      )}
    >
      {children}
    </span>
  );
}

/** The 22px radio mark of C1: a coral ring when chosen, a grey outline otherwise. */
function RadioMark({ checked }: { checked: boolean }) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        "mt-0.5 size-5.5 shrink-0 rounded-full bg-white",
        checked ? "border-7 border-coral" : "border-[1.5px] border-line",
      )}
    />
  );
}

function Price({
  option,
  checked,
  className,
}: {
  option: PlanOption;
  checked: boolean;
  className: string;
}) {
  return (
    <span className={cn("shrink-0 gap-0.5", className)}>
      <span
        className={cn(
          "text-heading-xs leading-tight font-black whitespace-nowrap",
          checked ? "text-white" : "text-ink",
        )}
      >
        {option.price}
      </span>
      <span className={cn("text-label leading-tight", checked ? "text-on-navy" : "text-muted")}>
        {option.unit}
      </span>
    </span>
  );
}

function PlanCard({
  option,
  checked,
  name,
  comingSoon,
  noteId,
}: {
  option: PlanOption;
  checked: boolean;
  name: string;
  comingSoon: string;
  noteId: string;
}) {
  return (
    <label
      className={cn(
        "flex w-full gap-4.5 rounded-option px-6 py-5.5 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-navy",
        checked ? "border-2 border-navy bg-navy" : "border border-line bg-white",
        option.available ? "cursor-pointer" : "cursor-not-allowed",
      )}
    >
      <input
        type="radio"
        name={name}
        value={option.id}
        checked={checked}
        disabled={!option.available}
        aria-describedby={option.available ? undefined : noteId}
        // Only the Basic plan can be chosen in Phase 3, and it is chosen already.
        onChange={() => undefined}
        className="sr-only"
      />
      <RadioMark checked={checked} />
      <span className="flex min-w-0 flex-1 flex-col gap-2">
        <span className="flex flex-wrap items-center gap-2.5">
          <span
            className={cn("text-title-sm leading-tight font-bold", checked ? "text-white" : "text-ink")}
          >
            {option.name}
          </span>
          <Tag tone={checked ? "coral" : "lavender"}>{option.badge}</Tag>
          {!option.available && <Tag tone="neutral">{comingSoon}</Tag>}
        </span>
        <span className={cn("text-body-sm leading-tight", checked ? "text-on-navy" : "text-muted")}>
          {option.tagline}
        </span>
        {/* Phones: the price under the tagline, so the chips keep the width. */}
        <Price option={option} checked={checked} className="flex-row items-baseline gap-1.5 sm:hidden" />
        <span className="flex flex-wrap gap-2">
          {option.chips.map((chip) => (
            <span
              key={chip}
              className={cn(
                "rounded-full px-2.5 py-1.25 text-caption leading-tight font-medium whitespace-nowrap",
                checked ? "bg-white/12 text-white" : "border border-line bg-white text-navy",
              )}
            >
              {chip}
            </span>
          ))}
        </span>
      </span>
      <Price option={option} checked={checked} className="hidden flex-col items-end sm:flex" />
    </label>
  );
}

/** C1 · Step 1 · Choose plan (2246:29). Basic is chosen; Group and Custom come in Phase 3b. */
function PlanStep({ step }: StepProps) {
  const { config, text } = useBookingSetup();
  const ids = useId();
  const noteId = `${ids}-note`;
  const basicIncludes = config.items
    .filter((item) => item.includedInBasic > 0)
    .map(({ name, includedInBasic }) =>
      includedInBasic === 1
        ? fill(text.includesOne, { item: name.toLowerCase() })
        : fill(text.includesUpTo, { count: includedInBasic, items: `${name.toLowerCase()}s` }),
    );

  const options: PlanOption[] = [
    { id: "basic", ...text.plans.basic, chips: basicIncludes, available: true },
    { id: "group", ...text.plans.group, available: config.plans.group.available },
    { id: "custom", ...text.plans.custom, available: config.plans.custom.available },
  ];

  return (
    <>
      <StepHeading
        eyebrow={fill(text.stepOf, { step, total: 5 })}
        title={text.planTitle}
        lead={text.planLead}
      />
      <fieldset className="flex w-full flex-col gap-6">
        <legend className="sr-only">{text.planGroupLabel}</legend>
        {options.map((option) => (
          <PlanCard
            key={option.id}
            option={option}
            checked={option.id === "basic"}
            name={`${ids}-plan`}
            comingSoon={text.comingSoon}
            noteId={noteId}
          />
        ))}
        <p id={noteId} className="sr-only">
          {text.planNotAvailable}
        </p>
      </fieldset>
      <Link href={`${routes.pricing}#calculator`} className="text-body-md font-bold">
        {text.priceCalculator}
      </Link>
    </>
  );
}

export const planStep: StepDefinition = {
  step: 1,
  built: true,
  Component: PlanStep,
};
