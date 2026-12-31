import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Container } from "@/components/layout/container";
import { sections } from "./_sections";

export const metadata: Metadata = {
  title: "Component sheet",
  description: "Every shared component, for comparing with the design in Figma.",
  robots: { index: false, follow: false },
};

/** Read while the site is built, so changing the variable later needs a new build. */
const isAvailable =
  process.env.NODE_ENV !== "production" || process.env.SHOW_COMPONENT_SHEET === "true";

export default function ComponentSheetPage() {
  if (!isAvailable) notFound();

  return (
    <main id="main-content" tabIndex={-1} className="flex-1 pb-section outline-none">
      <Container className="py-10">
        <h1 className="text-heading font-bold">Component sheet</h1>
        <p className="mt-2 max-w-180 text-ink-light">
          Every shared component of the website, for comparing with the design in Figma. The grey
          text under each example names the options that produce it. Without grey text, or where it
          says “default”, no option is set.
        </p>
      </Container>

      <nav
        aria-label="Contents"
        className="z-20 border-y border-line bg-white py-3 lg:sticky lg:top-0"
      >
        <Container>
          <ol className="grid grid-cols-2 gap-x-5 text-body-sm font-medium text-navy sm:grid-cols-3 lg:flex lg:flex-wrap">
            {sections.map(({ id, title }, index) => (
              <li key={id}>
                <a href={`#${id}`} className="block py-1.5 underline-offset-4 hover:underline">
                  {index + 1}. {title}
                </a>
              </li>
            ))}
          </ol>
        </Container>
      </nav>

      {sections.map(({ id, title, note, content, fullWidth }, index) => (
        <section
          key={id}
          id={id}
          aria-labelledby={`${id}-heading`}
          className="scroll-mt-4 pt-14 lg:scroll-mt-20"
        >
          <Container>
            <h2 id={`${id}-heading`} className="text-title-lg font-bold">
              {index + 1}. {title}
            </h2>
            <p className="mt-1 max-w-180 text-body-md text-ink-light">{note}</p>
          </Container>
          {fullWidth ? content : <Container>{content}</Container>}
        </section>
      ))}
    </main>
  );
}
