import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

type PageHeroSize = "default" | "compact";

export type PageHeroProps = {
  /** Small line above the heading. It is shown in capitals. */
  eyebrow: string;
  /** The page's <h1>. Wrap the coral part in <em>: Simple <em>pricing</em>. */
  title: ReactNode;
  lead?: ReactNode;
  /**
   * default: 48px title, for Pricing, How it works, About and Contact. compact: 44px title and less
   * space, for the policy pages.
   */
  size?: PageHeroSize;
  className?: string;
};

const sizeClasses: Record<PageHeroSize, { band: string; title: string }> = {
  default: { band: "gap-4 md:pt-18 md:pb-14", title: "md:text-display" },
  compact: { band: "gap-3 md:pt-14 md:pb-12", title: "md:text-heading-xl" },
};

/** Lavender band at the top of the inner public pages, with the page's only <h1>. */
export function PageHero({ eyebrow, title, lead, size = "default", className }: PageHeroProps) {
  return (
    <header
      className={cn(
        "flex flex-col items-center bg-lavender-soft px-gutter py-10 text-center",
        sizeClasses[size].band,
        className,
      )}
    >
      <p className="text-label font-bold text-coral uppercase">{eyebrow}</p>
      <h1
        className={cn(
          "text-heading font-bold text-balance text-ink [&_em]:text-coral [&_em]:not-italic",
          sizeClasses[size].title,
        )}
      >
        {title}
      </h1>
      {lead && <p className="max-w-190 text-body text-muted md:text-lead">{lead}</p>}
    </header>
  );
}
