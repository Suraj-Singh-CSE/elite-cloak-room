import { useId, type ReactNode } from "react";
import { Container } from "@/components/layout/container";
import { cn } from "@/lib/cn";
import { SectionHeading, type SectionHeadingProps } from "./section-heading";

type PageSectionBackground = "white" | "page" | "lavender" | "page-lavender";

export type PageSectionProps = {
  /** The section's heading. Its id is set here and used for `aria-labelledby`. */
  heading?: Omit<SectionHeadingProps, "id" | "as">;
  /** Name for screen readers when the section has no visible heading. */
  label?: string;
  /**
   * Default: white. The design alternates white and page grey from one section to the next.
   * page-lavender is the blue-grey of "Our Presence" on About Us.
   */
  background?: PageSectionBackground;
  /** md (default) is 80px above and below, as on the inner pages. lg is 100px, as on the home page. */
  spacing?: "md" | "lg";
  /** For links to the section, such as /pricing#faq. */
  id?: string;
  className?: string;
  children: ReactNode;
};

const backgroundClasses: Record<PageSectionBackground, string> = {
  white: "bg-white",
  page: "bg-page",
  lavender: "bg-lavender-soft",
  "page-lavender": "bg-page-lavender",
};

/** One band of a public page: background, site width, heading and 32px down to the content. */
export function PageSection({
  heading,
  label,
  background = "white",
  spacing = "md",
  id,
  className,
  children,
}: PageSectionProps) {
  const headingId = useId();

  return (
    <section
      id={id}
      aria-labelledby={heading ? headingId : undefined}
      aria-label={heading ? undefined : label}
      className={cn(
        "scroll-mt-4 py-12",
        spacing === "md" ? "md:py-section" : "md:py-25",
        backgroundClasses[background],
        className,
      )}
    >
      <Container className="flex flex-col gap-8">
        {heading && <SectionHeading {...heading} id={headingId} />}
        {children}
      </Container>
    </section>
  );
}
