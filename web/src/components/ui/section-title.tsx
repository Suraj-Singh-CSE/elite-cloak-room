import type { ReactNode } from "react";

export type SectionTitleProps = {
  /** Wrap the bold part in <strong>: <strong>Add</strong>-ons. */
  children: ReactNode;
  /** Default: h2. */
  as?: "h2" | "h3";
  /** For the section's `aria-labelledby`. */
  id?: string;
  className?: string;
};

/** Heading of a page section, with a coral bar under it. */
export function SectionTitle({ children, as: Heading = "h2", id, className }: SectionTitleProps) {
  return (
    <div className={className}>
      <Heading
        id={id}
        className="text-heading-xs leading-tight font-normal text-ink md:text-heading-lg [&_strong]:font-bold"
      >
        {children}
      </Heading>
      <div aria-hidden="true" className="mt-2.5 h-1 w-32.5 bg-coral" />
    </div>
  );
}
