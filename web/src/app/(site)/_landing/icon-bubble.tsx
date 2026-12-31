import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

/** A 60px white circle with a soft shadow and a 32px icon, as on the hero and service cards. */
export function IconBubble({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <span
      className={cn(
        "flex size-15 shrink-0 items-center justify-center rounded-full bg-white text-navy shadow-card",
        className,
      )}
    >
      {children}
    </span>
  );
}
