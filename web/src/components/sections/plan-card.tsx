import type { ReactNode } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Badge } from "@/components/ui/badge";
import { Button, ButtonLink } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import { CheckList } from "./check-list";

export type PlanCardProps = {
  /** Such as "Basic Plan". */
  name: string;
  /** Short line under the name. */
  tagline?: string;
  /** Tag beside the name, such as "Most popular". Coral on the featured card, lavender on others. */
  badge?: string;
  /** From packages/config, in paise: settings.plans.basic.pricePaise. Never a number typed here. */
  pricePaise: number;
  /** Word before the price, such as "From". */
  pricePrefix?: string;
  /** Small text after the price, such as "/ 60 days" or "/ person". */
  priceUnit?: string;
  /** What the plan includes. */
  features: readonly ReactNode[];
  /**
   * The button. Leave out `href` for a plan that cannot be booked yet, such as one whose feature
   * switch is off: the button is then shown disabled.
   */
  action: { label: string; href?: string };
  /** The recommended plan: navy, with a shadow and a coral button. */
  featured?: boolean;
  /** Button of a plan that is not featured. Default: primary (navy). */
  actionVariant?: "primary" | "outline";
  /** Default: h3, for cards under a section's h2. */
  headingLevel?: "h2" | "h3";
  className?: string;
};

/** A pricing plan, as on the home page and the Pricing page. */
export function PlanCard({
  name,
  tagline,
  badge,
  pricePaise,
  pricePrefix,
  priceUnit,
  features,
  action,
  featured = false,
  actionVariant = "primary",
  headingLevel: Heading = "h3",
  className,
}: PlanCardProps) {
  const price = formatRupees(pricePaise);

  return (
    <article
      className={cn(
        "flex flex-col gap-3.5 rounded-xl p-5",
        featured ? "bg-navy text-white shadow-feature" : "border border-line bg-white text-ink",
        className,
      )}
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Heading className={cn("text-title-sm font-bold", featured ? "text-white" : "text-navy")}>
          {name}
        </Heading>
        {badge && (
          <Badge tone={featured ? "coral" : "lavender"} size="plan">
            {badge}
          </Badge>
        )}
      </div>
      {tagline && (
        <p className={cn("text-body-sm", featured ? "text-on-navy" : "text-ink-light")}>
          {tagline}
        </p>
      )}
      <p className="flex flex-wrap items-baseline gap-1.5">
        <span className={cn("text-heading-sm font-black", featured ? "text-white" : "text-navy")}>
          {pricePrefix ? `${pricePrefix} ${price}` : price}
        </span>
        {priceUnit && (
          <span className={cn("text-body-sm", featured ? "text-on-navy-muted" : "text-faint")}>
            {priceUnit}
          </span>
        )}
      </p>
      <CheckList items={features} tone={featured ? "coral" : "success"} />
      {action.href ? (
        <ButtonLink
          href={action.href}
          variant={featured ? "accent" : actionVariant}
          fullWidth
          className="mt-auto"
        >
          {action.label}
        </ButtonLink>
      ) : (
        <Button
          disabled
          variant={featured ? "accent" : actionVariant}
          fullWidth
          className="mt-auto"
        >
          {action.label}
        </Button>
      )}
    </article>
  );
}
