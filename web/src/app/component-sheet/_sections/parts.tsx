import type { ReactNode } from "react";
import type { NavbarProps } from "@/components/layout/navbar";
import { cn } from "@/lib/cn";

/** Small heading for a group of examples. */
export function GroupTitle({ children }: { children: ReactNode }) {
  return <h3 className="mt-8 mb-4 text-body font-bold text-navy">{children}</h3>;
}

type ExampleProps = {
  /** The props that produce this example, such as variant="accent". */
  caption: string;
  onNavy?: boolean;
  className?: string;
  children: ReactNode;
};

/** One example with its caption below it. */
export function Example({ caption, onNavy = false, className, children }: ExampleProps) {
  return (
    <div className={cn("min-w-0", className)}>
      {children}
      <p
        className={cn("mt-1.5 text-caption wrap-anywhere", onNavy ? "text-on-navy" : "text-muted")}
      >
        {caption}
      </p>
    </div>
  );
}

/** Lines above and below a navbar, over the full width of the screen. */
export function NavbarFrame({
  variant = "site",
  children,
}: {
  variant?: NavbarProps["variant"];
  children: ReactNode;
}) {
  return (
    <div
      className={cn(
        "border-line",
        // The dashboard navbar has its own line below. The site navbar has no space below on
        // large screens, so the frame adds some.
        variant === "dashboard" ? "border-t" : "border-y lg:pb-6",
      )}
    >
      {children}
    </div>
  );
}
