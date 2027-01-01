"use client";

import { StateCard } from "../_flow/states";
import { useBookingSetup } from "../_flow/config-context";
import { fill } from "../_flow/fill";
import { StepHeading } from "../_flow/step-layout";
import type { StepProps } from "../_flow/steps";

/**
 * The placeholder of a step that is not built yet. Production builds never show it (see
 * `StepDefinition.built`); `next dev` does, so the flow can be clicked through.
 */
export function NotBuiltStep({ step }: StepProps) {
  const { text } = useBookingSetup();
  return (
    <>
      <StepHeading eyebrow={fill(text.stepOf, { step, total: 5 })} title={text.steps[step]} />
      <StateCard icon="clock" title={text.comingSoon} headingLevel="h2">
        {fill(text.devPlaceholder, { step })}
      </StateCard>
    </>
  );
}
