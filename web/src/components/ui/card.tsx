import type { HTMLAttributes, Ref } from "react";
import { cn } from "@/lib/cn";

type CardVariant = "elevated" | "bordered" | "lavender" | "navy";

export type CardProps = HTMLAttributes<HTMLElement> & {
  /** The HTML element, for when the card is a section, an article or a list item. */
  as?: "div" | "section" | "article" | "li";
  /** Default: elevated (white with a shadow). */
  variant?: CardVariant;
  /** Turns off the inner spacing, so it can be set with `className`. */
  flush?: boolean;
  ref?: Ref<HTMLElement>;
};

const variantClasses: Record<CardVariant, string> = {
  elevated: "rounded-2xl bg-white shadow-card",
  bordered: "rounded-xl border border-line bg-white",
  lavender: "rounded-2xl bg-lavender-soft",
  navy: "rounded-3xl bg-navy text-white",
};

/* Large cards have smaller side spacing on phones. */
const paddingClasses: Record<CardVariant, string> = {
  elevated: "px-5 py-6 sm:px-7",
  bordered: "p-5",
  lavender: "p-6",
  navy: "px-6 py-8 sm:px-9",
};

export function Card({
  as: Tag = "div",
  variant = "elevated",
  flush = false,
  className,
  ref,
  ...props
}: CardProps) {
  return (
    <Tag
      {...props}
      // TypeScript cannot match one ref to several possible elements.
      ref={ref as Ref<never>}
      className={cn(variantClasses[variant], !flush && paddingClasses[variant], className)}
    />
  );
}
