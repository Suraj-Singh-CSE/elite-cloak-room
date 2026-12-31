import { useId } from "react";
import { Container } from "@/components/layout/container";
import { SectionTitle } from "@/components/ui/section-title";
import type { aboutStory } from "@/content/about";

type StorySectionProps = { story: typeof aboutStory };

/** "Our story": the text on the left, the founder or team photo on the right. */
export function StorySection({ story }: StorySectionProps) {
  const headingId = useId();

  return (
    <section aria-labelledby={headingId} className="bg-white py-12 md:py-section">
      <Container className="flex flex-col gap-10 lg:flex-row lg:items-center lg:gap-20">
        <div className="flex min-w-0 flex-1 flex-col gap-5">
          <SectionTitle id={headingId}>
            <strong>{story.titleBold}</strong> {story.titleRest}
          </SectionTitle>
          {story.paragraphs.map((paragraph) => (
            <p key={paragraph} className="text-body-lg leading-6.75 text-muted">
              {paragraph}
            </p>
          ))}
          <p className="text-body-lg leading-6.75 text-coral">{story.placeholder}</p>
        </div>
        {/* The photo is not in the repository yet: a labelled box shows where it goes. */}
        <div
          role="img"
          aria-label={`${story.photo.title}: ${story.photo.note.toLowerCase()}`}
          className="flex aspect-[13/10] w-full shrink-0 flex-col items-center justify-center gap-2 rounded-3xl border-[1.5px] border-dashed border-lavender bg-lavender-faint text-center lg:h-100 lg:w-130 lg:aspect-auto"
        >
          <span aria-hidden="true" className="text-body-md leading-tight font-bold text-navy">
            {story.photo.title}
          </span>
          <span aria-hidden="true" className="text-label leading-tight text-muted">
            {story.photo.note}
          </span>
        </div>
      </Container>
    </section>
  );
}
