import { PolicyPage, policyMetadata } from "@/components/policies/policy-page";

export const metadata = policyMetadata("privacy");

export default function PrivacyPage() {
  return <PolicyPage slug="privacy" />;
}
