import Image from "next/image";
import { PageSection } from "@/components/sections/page-section";
import { SectionHeading } from "@/components/sections/section-heading";
import { StepList, type Step } from "@/components/sections/step-list";
import { landingSteps, type LandingStepId } from "@/content/landing";
import { IllustrationPlaceholder } from "./illustration-placeholder";
import { TruckBadge } from "./landing-images";

/*
 * Sizes of the illustrations in Figma: 600 × 400 for the first two, 400 × 400 for the others. The
 * plain StepList gives each illustration a 600px column, which narrows on smaller screens.
 */
const mediaClasses: Record<LandingStepId, string> = {
  book: "aspect-[3/2] w-full",
  "pick-up": "aspect-[3/2] w-full",
  store: "aspect-square w-full max-w-100",
  "drop-off": "aspect-square w-full max-w-100",
};

/*
 * At 1440px and wider the steps sit as in Figma: 95px in from the content's left edge, 1150px wide,
 * and 950px for the even steps, whose text then starts 650px in. Below that, StepList's own layout
 * applies. The dashed arrows between the steps only fit the Figma layout, so they show only there.
 */
const figmaLayout =
  "min-[1440px]:ml-23.75 min-[1440px]:w-287.5 min-[1440px]:[&>li:nth-child(even)>div]:w-237.5";

/** Figma: "Operation Mode — 4 steps", frame 2117:28. */
export function LandingOperation() {
  const { title } = landingSteps;
  const steps: Step[] = landingSteps.steps.map((step) => ({
    ...step,
    media: (
      <IllustrationPlaceholder
        label={landingSteps.illustrationLabels[step.id]}
        className={mediaClasses[step.id]}
      />
    ),
  }));

  return (
    <PageSection label={`${title.bold} ${title.rest}`} className="md:pt-17 md:pb-18.75">
      <div className="relative flex justify-center md:h-51 md:items-end">
        <span className="absolute top-0 left-0 max-md:hidden">
          <TruckBadge raised />
        </span>
        <SectionHeading
          align="center"
          title={
            <>
              <strong>{title.bold}</strong> {title.rest}
            </>
          }
        />
      </div>

      <div className="relative md:mt-4.5">
        <Image
          src="/illustrations/landing-step-connectors.svg"
          alt=""
          width={603}
          height={1104}
          unoptimized
          className="pointer-events-none absolute top-86.5 left-67.5 hidden max-w-none min-[1440px]:block"
        />
        <StepList steps={steps} variant="plain" className={figmaLayout} />
      </div>
    </PageSection>
  );
}
