import type { ComponentProps } from "react";
import NextLink from "next/link";
import { cn } from "@/lib/cn";
import { linkTarget } from "@/lib/link-target";

type LinkVariant = "accent" | "muted" | "on-navy";

export type LinkProps = ComponentProps<typeof NextLink> & {
  /** Default: accent (coral). */
  variant?: LinkVariant;
};

const variantClasses: Record<LinkVariant, string> = {
  accent: "text-coral",
  muted: "text-muted",
  "on-navy": "text-lavender",
};

/** Bold text link. It takes the font size of the text around it. */
export function Link({ variant = "accent", className, ...props }: LinkProps) {
  return (
    <NextLink
      {...props}
      {...linkTarget(props)}
      className={cn(
        "rounded-xs font-bold underline-offset-4 hover:underline",
        variantClasses[variant],
        className,
      )}
    />
  );
}
