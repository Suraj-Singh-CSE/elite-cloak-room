import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

export type PillProps = ComponentProps<"span"> & {
  /** sm (default) is 32px high, for lists such as cities. md is 39px high, for topics. */
  size?: "sm" | "md";
};

/** White rounded label that is not clickable. */
export function Pill({ size = "sm", className, ...props }: PillProps) {
  return (
    <span
      {...props}
      className={cn(
        "inline-flex items-center rounded-full border bg-white whitespace-nowrap text-navy",
        size === "sm"
          ? "h-8 border-lavender-line px-3 text-label font-medium"
          : "h-9.75 border-line px-4.5 text-body-sm font-bold",
        className,
      )}
    />
  );
}
