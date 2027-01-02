import Image from "next/image";
import { ButtonLink } from "@/components/ui/button";
import { Link } from "@/components/ui/link";
import { Container } from "@/components/layout/container";
import { landingHero } from "@/content/landing";
import { illustrations } from "@/lib/illustrations";
import { routes } from "@/lib/routes";
import { IconBubble } from "./icon-bubble";
import { TruckFastIcon, WarehouseIcon } from "./landing-images";

/*
 * Figma: hero group 2081:1430, text 2081:1476 and "Hero CTAs" 2081:6689. On wide screens the parts
 * sit where Figma puts them, measured from the left edge of the content and the top of <main>. The
 * large circle reaches up behind the navbar, which has no background. The illustration is the
 * largest thing in the first view (the LCP), so it is preloaded and fetched first. `preload`
 * replaces `priority`, which Next.js 16 deprecates.
 */
export function LandingHero() {
  const { title } = landingHero;

  return (
    <section aria-labelledby="landing-title" className="overflow-x-clip">
      <Container className="relative flex flex-col gap-10 pt-8 pb-12 xl:block xl:h-194.5 xl:p-0">
        <div aria-hidden="true" className="max-xl:hidden">
          <span className="pointer-events-none absolute -top-39.75 -left-138.5 -z-10 size-224 rounded-full border border-lavender/50" />
          <IconBubble className="absolute top-15.75 left-66">
            <TruckFastIcon />
          </IconBubble>
          {/* 88px left of the content, so it only fits from 1440px. */}
          <IconBubble className="absolute top-173.5 -left-22 max-[1439px]:hidden">
            <WarehouseIcon />
          </IconBubble>
        </div>

        <div className="flex flex-col gap-8 xl:absolute xl:top-55.5 xl:-left-1 xl:w-149">
          <div className="flex flex-col gap-5">
            <h1
              id="landing-title"
              className="text-heading leading-normal font-semibold text-ink xl:text-display-sm xl:leading-normal"
            >
              {title.before}{" "}
              <span className="text-heading-lg leading-normal font-bold text-coral xl:text-display xl:leading-normal">
                {title.highlight}
              </span>{" "}
              {title.after}
            </h1>
            <div className="text-body-sm leading-normal text-ink-light">
              <p className="font-bold">{landingHero.intro}</p>
              <p className="mt-5.25">{landingHero.text}</p>
            </div>
          </div>
          <div className="flex flex-wrap items-center gap-5">
            <ButtonLink href={routes.book} size="xl" className="min-w-36.5">
              {landingHero.primaryAction}
            </ButtonLink>
            <Link
              href={routes.pricing}
              className="inline-flex min-h-14 items-center px-3 text-body-sm"
            >
              {landingHero.secondaryAction}
              <span aria-hidden="true">&nbsp;→</span>
            </Link>
          </div>
        </div>

        <Image
          {...illustrations.landingHero}
          alt={landingHero.illustrationAlt}
          unoptimized
          preload
          fetchPriority="high"
          className="mx-auto aspect-[700/594] h-auto w-full max-w-175 object-contain xl:absolute xl:top-20.5 xl:left-146.5 xl:aspect-auto xl:h-148.5 xl:w-175 xl:max-w-[calc(50vw-16px)]"
        />
      </Container>
    </section>
  );
}
