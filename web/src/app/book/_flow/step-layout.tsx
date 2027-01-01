import type { ComponentProps, ReactNode } from "react";
import { cn } from "@/lib/cn";

/**
 * The body of C1–C5 at 1440px: the step's column (flexible) and the 380px card on the right, 40px
 * apart, 48px below the top bar. Below 1024px the card goes under the step.
 */
export function FlowBody({
  children,
  aside,
  centered = false,
}: {
  children: ReactNode;
  aside?: ReactNode;
  /** A state without a step, such as C9's "You have an unfinished booking": one 520px column. */
  centered?: boolean;
}) {
  return (
    <div className="mx-auto flex w-full max-w-site flex-col gap-10 px-gutter pt-8 pb-20 lg:flex-row lg:items-start lg:px-0 lg:pt-12">
      <div
        className={cn(
          "flex min-w-0 flex-1 flex-col items-start gap-6",
          centered && "mx-auto w-full max-w-130 lg:pt-10",
        )}
      >
        {children}
      </div>
      {aside && <aside className="w-full shrink-0 lg:sticky lg:top-6 lg:w-95">{aside}</aside>}
    </div>
  );
}

/** "Step 2 of 5", the step's title (the page's only <h1>) and its lead. */
export function StepHeading({
  eyebrow,
  title,
  lead,
  className,
}: {
  eyebrow?: string;
  title: string;
  lead?: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn("flex flex-col items-start gap-2 leading-tight", className)}>
      {eyebrow && <p className="text-label leading-tight font-bold text-coral">{eyebrow}</p>}
      <h1 className="text-heading-xs leading-tight font-bold text-ink sm:text-heading">{title}</h1>
      {lead && <p className="text-body leading-tight text-muted">{lead}</p>}
    </div>
  );
}

/** A white card of a step's column: 20px corners, 28px × 24px inside, as in C2. */
export function StepCard({
  className,
  children,
  ...props
}: ComponentProps<"section">) {
  return (
    <section
      {...props}
      className={cn(
        "flex w-full flex-col items-start gap-1 rounded-2xl bg-white px-5 py-6 shadow-card sm:px-7",
        className,
      )}
    >
      {children}
    </section>
  );
}
