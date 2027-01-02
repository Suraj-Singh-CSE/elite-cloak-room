import { StepRoute } from "../../_flow/flow-route";

/** One step of the flow, C1–C5: see app/book/_steps. */
export default async function BookingStepPage({
  params,
}: PageProps<"/book/[bookingId]/[step]">) {
  const { step } = await params;
  return <StepRoute step={step} />;
}
