import { routes } from "@/lib/routes";

/** The policy pages, in the order of the policy menu. Each has a Markdown file named after its slug. */
export const policies = [
  { slug: "terms", label: "Terms of Use", href: routes.terms },
  { slug: "privacy", label: "Privacy Policy", href: routes.privacy },
  { slug: "refund-policy", label: "Refund & Cancellation", href: routes.refundPolicy },
  { slug: "items-we-cant-store", label: "Items we can't store", href: routes.itemsWeCantStore },
] as const;

export type PolicySlug = (typeof policies)[number]["slug"];

export function isPolicySlug(value: string): value is PolicySlug {
  return policies.some((policy) => policy.slug === value);
}
