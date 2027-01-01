import type { StepDefinition } from "../_flow/steps";
import { NotBuiltStep } from "./not-built";

/**
 * C5 · Step 5 · Review & pay. PLACEHOLDER: part 3.7 replaces this file with the real step,
 * `built: true`, and an `Aside` with "Price details" and "Pay" (C5 has no "Your booking" card).
 */
export const payStep: StepDefinition = {
  step: 5,
  built: false,
  Component: NotBuiltStep,
};
