import { PolicyPage, policyMetadata } from "@/components/policies/policy-page";

export const metadata = policyMetadata("refund-policy");

export default function RefundPolicyPage() {
  return <PolicyPage slug="refund-policy" />;
}
