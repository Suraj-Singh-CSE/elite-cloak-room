import { PolicyPage, policyMetadata } from "@/components/policies/policy-page";

export const metadata = policyMetadata("items-we-cant-store");

export default function ItemsWeCantStorePage() {
  return <PolicyPage slug="items-we-cant-store" />;
}
