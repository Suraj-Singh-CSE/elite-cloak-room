import { PolicyPage, policyMetadata } from "@/components/policies/policy-page";

export const metadata = policyMetadata("terms");

export default function TermsPage() {
  return <PolicyPage slug="terms" />;
}
