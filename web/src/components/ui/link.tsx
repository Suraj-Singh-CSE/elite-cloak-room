import type { ComponentProps } from "react";
import NextLink from "next/link";
import { AuthAwareLink } from "@/components/auth/auth-aware-link";
import { needsLogin } from "@/lib/auth-links";
import { cn } from "@/lib/cn";
import { linkTarget } from "@/lib/link-target";
import { prefetchFor } from "@/lib/routes";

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

/**
 * Bold text link. It takes the font size of the text around it. Without `prefetch`, it preloads
 * only pages that are built; see `prefetchFor`.
 */
export function Link({ variant = "accent", className, ...props }: LinkProps) {
  // Pages that need a login, such as /book, go through /login for visitors.
  const LinkComponent = needsLogin(props.href) ? AuthAwareLink : NextLink;
  return (
    <LinkComponent
      {...props}
      prefetch={props.prefetch === undefined ? prefetchFor(props.href) : props.prefetch}
      {...linkTarget(props)}
      className={cn(
        "rounded-xs font-bold underline-offset-4 hover:underline",
        variantClasses[variant],
        className,
      )}
    />
  );
}
