import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

type BadgeTone = "lavender" | "success" | "warning" | "coral-soft" | "neutral" | "navy" | "coral";
type BadgeSize = "xs" | "sm" | "plan" | "status";

export type BadgeProps = ComponentProps<"span"> & {
  /** Default: lavender. */
  tone?: BadgeTone;
  /**
   * sm (default) is 22px high. xs is 18px high, as "LIVE" on a campus card. plan is for tags on plan
   * cards, status for the main booking.
   */
  size?: BadgeSize;
  /** Adds a dot before the text, as in "In storage". */
  dot?: boolean;
};

const toneClasses: Record<BadgeTone, string> = {
  lavender: "bg-lavender-soft text-navy",
  success: "bg-success-soft text-success",
  warning: "bg-warning-soft text-warning",
  "coral-soft": "bg-coral-soft text-coral",
  neutral: "bg-divider text-muted",
  navy: "bg-navy text-white",
  coral: "bg-coral text-white",
};

const sizeClasses: Record<BadgeSize, string> = {
  xs: "h-4.5 px-2 text-micro font-bold",
  sm: "h-5.5 px-2.5 text-caption font-bold",
  plan: "h-6 px-2.5 text-label font-semibold",
  status: "h-6 px-3 text-caption font-bold",
};

/** Small status tag. The text must say the status, because colour alone is not enough. */
export function Badge({
  tone = "lavender",
  size = "sm",
  dot = false,
  className,
  children,
  ...props
}: BadgeProps) {
  return (
    <span
      {...props}
      className={cn(
        "inline-flex items-center gap-1 rounded-full whitespace-nowrap",
        toneClasses[tone],
        sizeClasses[size],
        className,
      )}
    >
      {dot && <span aria-hidden="true" className="size-1.5 rounded-full bg-current" />}
      {children}
    </span>
  );
}
