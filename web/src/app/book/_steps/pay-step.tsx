import type { StepDefinition } from "../_flow/steps";
import { PayProvider } from "./pay/pay-context";
import { PayAside } from "./pay/price-card";
import { PayStep } from "./pay/review";

/**
 * C5 · Step 5 · Review & pay (2248:30) with the payment states of C9 (2251:28), part 3.7. A draft
 * is priced by the API on arrival (`quoteBooking`); "Price details" with Pay replaces the "Your
 * booking" card; the column and the card share their state through `PayProvider`. See
 * web/README.md, "Step 5 · Review & pay".
 */
export const payStep: StepDefinition = {
  step: 5,
  built: true,
  Component: PayStep,
  Aside: PayAside,
  Provider: PayProvider,
};
