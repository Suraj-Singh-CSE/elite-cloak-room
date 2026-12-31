import { PageSection } from "@/components/sections/page-section";
import { PlanCard } from "@/components/sections/plan-card";
import { Icon } from "@/components/ui/icon";
import { landingPricing } from "@/content/landing";
import type { LandingPlan } from "./landing-data";

export type LandingPricingProps = {
  subtitle: string;
  plans: readonly LandingPlan[];
  /** null while the early-bird switch is off: then the banner is not shown. */
  earlyBird: string | null;
  addOns: string;
};

/** Figma: "Pricing — Student-friendly plans", frame 2109:1450. */
export function LandingPricing({ subtitle, plans, earlyBird, addOns }: LandingPricingProps) {
  const { title } = landingPricing;

  return (
    <PageSection
      id="pricing"
      background="page"
      spacing="lg"
      heading={{
        title: (
          <>
            <strong>{title.bold}</strong> {title.rest}
          </>
        ),
        subtitle,
        align: "center",
      }}
    >
      <div className="flex flex-col gap-12 md:mt-4">
        {earlyBird && (
          <p className="flex items-center justify-center gap-3 rounded-lg bg-coral-soft px-4 py-3.5 text-center text-body font-bold text-coral">
            <Icon name="clock" />
            {earlyBird}
          </p>
        )}
        <ul className="grid items-start gap-6 md:grid-cols-3">
          {plans.map(({ id, ...plan }) => (
            <li key={id}>
              <PlanCard {...plan} />
            </li>
          ))}
        </ul>
        <p className="text-caption text-faint">{addOns}</p>
      </div>
    </PageSection>
  );
}
