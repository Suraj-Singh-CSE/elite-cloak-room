import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

/** Centres content at the site's width, with space at the edges of smaller screens. */
export function Container({ className, children }: { className?: string; children: ReactNode }) {
  return (
    <div className={cn("mx-auto w-full max-w-site px-gutter xl:px-0", className)}>{children}</div>
  );
}
