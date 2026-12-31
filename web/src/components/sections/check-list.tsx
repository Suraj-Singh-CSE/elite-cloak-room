import type { ReactNode } from "react";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";

type CheckListSize = "sm" | "md";
type CheckListTone = "success" | "coral";

export type CheckListProps = {
  items: readonly ReactNode[];
  /**
   * sm (default): 14px text with a plain 18px tick, as on plan cards. md: 16px text with a tick in
   * a soft coral circle, as in the "How it works" steps.
   */
  size?: CheckListSize;
  /** Colour of a plain tick. Default: success (green). A md list is always coral. */
  tone?: CheckListTone;
  className?: string;
};

/** List of points with a tick before each. The text takes the colour of its surroundings. */
export function CheckList({ items, size = "sm", tone = "success", className }: CheckListProps) {
  return (
    <ul
      className={cn(
        "flex flex-col",
        size === "sm" ? "gap-2 text-body-sm" : "gap-4.5 text-body font-medium",
        className,
      )}
    >
      {items.map((item, index) => (
        <li key={index} className={cn("flex items-start", size === "sm" ? "gap-2" : "gap-3")}>
          {size === "sm" ? (
            <Icon
              name="check"
              size={18}
              className={cn("mt-px", tone === "success" ? "text-success" : "text-coral")}
            />
          ) : (
            <span
              aria-hidden="true"
              className="flex size-5.5 shrink-0 items-center justify-center rounded-full bg-coral-soft text-coral"
            >
              <Icon name="check" size={13} />
            </span>
          )}
          <span>{item}</span>
        </li>
      ))}
    </ul>
  );
}
