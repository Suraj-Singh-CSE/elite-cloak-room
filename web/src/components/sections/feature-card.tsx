import type { ReactNode } from "react";
import { Card } from "@/components/ui/card";
import { Icon, type IconName } from "@/components/ui/icon";
import { cn } from "@/lib/cn";

type FeatureCardVariant = "lavender" | "white";

export type FeatureCardProps = {
  icon: IconName;
  title: string;
  description: ReactNode;
  /**
   * lavender (default): the safety cards on "How it works" and "About Us". white: the value cards
   * ("Our mission") on "About Us".
   */
  variant?: FeatureCardVariant;
  /**
   * stacked (default): icon above the title. inline: icon beside the title and text, as the offer
   * cards ("Ways to save") on Pricing.
   */
  layout?: "stacked" | "inline";
  /** li when the cards are in a <ul>, which is best for a row of them. Default: div. */
  as?: "div" | "li" | "article";
  /** Default: h3, for cards under a section's h2. */
  headingLevel?: "h3" | "h4";
  className?: string;
};

/** A benefit or value: a coral icon on a small square, a title and a short text. */
export function FeatureCard({
  icon,
  title,
  description,
  variant = "lavender",
  layout = "stacked",
  as,
  headingLevel: Heading = "h3",
  className,
}: FeatureCardProps) {
  const lavender = variant === "lavender";
  const inline = layout === "inline";

  const text = (
    <>
      <Heading
        className={cn(
          "leading-tight font-bold text-navy",
          lavender ? "text-body-lg" : "text-title-sm",
        )}
      >
        {title}
      </Heading>
      <div className={cn("text-muted", lavender ? "text-body-sm" : "text-body-md")}>
        {description}
      </div>
    </>
  );

  return (
    <Card
      as={as}
      variant={lavender ? "lavender" : "elevated"}
      flush={!lavender}
      className={cn(
        "flex items-start",
        inline ? "flex-row gap-4" : "flex-col gap-3",
        !lavender && "p-7",
        className,
      )}
    >
      <span
        className={cn(
          "flex shrink-0 rounded-lg p-3 text-coral",
          lavender ? "bg-white" : "bg-lavender-soft",
        )}
      >
        <Icon name={icon} />
      </span>
      {inline ? <div className="flex min-w-0 flex-1 flex-col gap-1.5">{text}</div> : text}
    </Card>
  );
}
