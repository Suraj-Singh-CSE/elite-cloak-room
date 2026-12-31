import type { ReactNode } from "react";
import { SectionTitle } from "@/components/ui/section-title";
import { cn } from "@/lib/cn";

export type SectionHeadingProps = {
  /** Wrap the bold part in <strong>: <strong>Which plan</strong> is right for me? */
  title: ReactNode;
  /** Optional small coral line above the title. It is shown in capitals. */
  eyebrow?: string;
  /** Optional line under the title. */
  subtitle?: ReactNode;
  /** left (default) on the inner pages, center on the home page. */
  align?: "left" | "center";
  /** Default: h2. */
  as?: "h2" | "h3";
  /** Id of the heading, for the section's `aria-labelledby`. */
  id?: string;
  className?: string;
};

/**
 * Heading of a page section: the title with its coral bar, and an optional eyebrow and subtitle.
 * Centred, the bar stays under the start of the title, as in the design.
 */
export function SectionHeading({
  title,
  eyebrow,
  subtitle,
  align = "left",
  as,
  id,
  className,
}: SectionHeadingProps) {
  const centred = align === "center";

  return (
    <div
      className={cn(
        "flex flex-col",
        centred ? "items-center gap-5 text-center" : "items-start gap-4 md:gap-8",
        className,
      )}
    >
      <div className={cn("flex flex-col gap-3", centred && "items-center")}>
        {eyebrow && <p className="text-label font-bold text-coral uppercase">{eyebrow}</p>}
        <SectionTitle as={as} id={id} className="text-left">
          {title}
        </SectionTitle>
      </div>
      {subtitle && (
        <p
          className={cn(
            centred ? "max-w-180 text-body text-ink-light md:text-lead" : "text-body text-muted",
          )}
        >
          {subtitle}
        </p>
      )}
    </div>
  );
}
