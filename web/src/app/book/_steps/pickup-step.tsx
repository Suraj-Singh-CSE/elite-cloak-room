import type { StepDefinition } from "../_flow/steps";
import { NotBuiltStep } from "./not-built";

/**
 * C3 · Step 3 · Pick-up. PLACEHOLDER: part 3.6 replaces this file with the real step (address, date
 * and time slot) and `built: true`, and a `canContinue` that asks for `booking.pickup`.
 */
export const pickupStep: StepDefinition = {
  step: 3,
  built: false,
  Component: NotBuiltStep,
};
