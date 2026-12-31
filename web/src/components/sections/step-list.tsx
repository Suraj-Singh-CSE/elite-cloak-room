import type { ReactNode } from "react";
import { cn } from "@/lib/cn";
import { CheckList } from "./check-list";

type StepVariant = "panel" | "plain";

export type Step = {
  /** Stable and unique in the list, such as "pick-up". */
  id: string;
  title: string;
  description: ReactNode;
  /** Ticked points under the description. */
  points?: readonly ReactNode[];
  /**
   * The illustration, usually a next/image with a meaningful alt text. With the panel variant it
   * sits on a lavender panel of 520 × 380 pixels; keep it within 470 × 313.
   */
  media?: ReactNode;
  /** Colour of the illustration panel (panel variant only). Default: lavender. */
  mediaBackground?: "lavender" | "page";
};

export type StepCardProps = Omit<Step, "id"> & {
  number: number;
  /** Side of the illustration on wide screens. Default: end (right). */
  mediaPosition?: "start" | "end";
  /**
   * panel (default): the "How it works" page, with ticked points and the illustration on a
   * lavender panel. plain: the home page, with a short text and the illustration on its own.
   */
  variant?: StepVariant;
  /** Default: h3, for steps under a section's h2. */
  headingLevel?: "h2" | "h3";
};

const textClasses: Record<StepVariant, string> = {
  panel: "min-w-0 flex-1 gap-4.5",
  plain: "gap-6 md:w-75 md:shrink-0 md:gap-10",
};

/** One numbered step with its illustration. Use it inside StepList, which numbers the steps. */
export function StepCard({
  number,
  title,
  description,
  points,
  media,
  mediaBackground = "lavender",
  mediaPosition = "end",
  variant = "panel",
  headingLevel: Heading = "h3",
}: StepCardProps) {
  const panel = variant === "panel";

  return (
    <div
      className={cn(
        "flex flex-col gap-8 md:items-center",
        panel ? "md:gap-20" : "md:justify-between md:gap-12",
        mediaPosition === "start" ? "md:flex-row-reverse" : "md:flex-row",
      )}
    >
      <div className={cn("flex flex-col", textClasses[variant])}>
        <Heading className="flex items-center gap-5 md:gap-7.5">
          <span
            aria-hidden="true"
            className="flex size-12.5 shrink-0 items-center justify-center rounded-full bg-plum text-title-lg font-bold text-white"
          >
            {number}
          </span>
          <span className="text-heading font-black text-coral md:text-display-sm">
            <span className="sr-only">Step {number}:</span> {title}
          </span>
        </Heading>
        <div
          className={cn(
            panel ? "text-body text-muted md:text-body-lg" : "text-body-sm text-ink-light",
          )}
        >
          {description}
        </div>
        {points && points.length > 0 && <CheckList items={points} size="md" />}
      </div>
      {media &&
        (panel ? (
          <div
            className={cn(
              "flex aspect-[520/380] w-full shrink-0 items-center justify-center overflow-hidden rounded-4xl p-6 md:w-130",
              mediaBackground === "page" ? "bg-page" : "bg-lavender-soft",
            )}
          >
            {media}
          </div>
        ) : (
          <div className="w-full shrink-0 md:w-150 md:min-w-0 md:shrink">{media}</div>
        ))}
    </div>
  );
}

export type StepListProps = {
  steps: readonly Step[];
  variant?: StepVariant;
  /** Where the first step's illustration goes; the next steps alternate. Default: end (right). */
  firstMedia?: "start" | "end";
  headingLevel?: "h2" | "h3";
  className?: string;
};

/** The numbered steps of the service, as on the home page and the "How it works" page. */
export function StepList({
  steps,
  variant = "panel",
  firstMedia = "end",
  headingLevel,
  className,
}: StepListProps) {
  const other = firstMedia === "end" ? "start" : "end";

  return (
    <ol className={cn("flex flex-col", variant === "panel" ? "gap-20" : "gap-12.5", className)}>
      {steps.map(({ id, ...step }, index) => (
        <li key={id}>
          <StepCard
            {...step}
            number={index + 1}
            variant={variant}
            mediaPosition={index % 2 === 0 ? firstMedia : other}
            headingLevel={headingLevel}
          />
        </li>
      ))}
    </ol>
  );
}
