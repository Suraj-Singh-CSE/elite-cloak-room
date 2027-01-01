import type { StepRegistry } from "../_flow/steps";
import { confirmation } from "./confirmation";
import { itemsStep } from "./items-step";
import { payStep } from "./pay-step";
import { pickupStep } from "./pickup-step";
import { planStep } from "./plan-step";
import { storageStep } from "./storage-step";

/**
 * The steps of the booking flow, C1–C5, in order, and the confirmation (C6). Each entry lives in
 * its own file; a part that builds a step replaces that file only. See web/README.md, "Booking flow".
 */
export const bookingSteps: StepRegistry = {
  steps: [planStep, itemsStep, pickupStep, storageStep, payStep],
  confirmation,
};
