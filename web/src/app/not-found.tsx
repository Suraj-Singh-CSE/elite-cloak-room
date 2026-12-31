import type { Metadata } from "next";
import { SiteShell } from "@/components/layout/site-shell";
import { NotFoundIllustration } from "@/components/illustrations/not-found-illustration";
import { ButtonLink } from "@/components/ui/button";
import { Link } from "@/components/ui/link";
import { prefetchFor, routes } from "@/lib/routes";

export const metadata: Metadata = {
  title: "Page not found",
  robots: { index: false, follow: true },
};

const popularLinks = [
  { label: "Pricing", href: routes.pricing },
  { label: "How it works", href: routes.howItWorks },
  { label: "My bookings", href: routes.bookings },
  { label: "Contact & Support", href: routes.support },
];

export default function NotFound() {
  return (
    // Next.js shows this page without the layout in (site), so it adds the navbar and footer itself.
    // The grey background reaches the footer on screens taller than the page.
    <SiteShell mainClassName="bg-page">
      <div className="px-gutter pt-16 pb-20 md:pt-27.5 md:pb-32.5">
        <div className="mx-auto flex max-w-site flex-col items-center gap-5.5 text-center">
          <NotFoundIllustration />

          <h1 className="text-heading leading-tight font-bold text-balance text-ink md:text-heading-lg">
            <span className="sr-only">Page not found. </span>
            This page went home for the break.
          </h1>
          <p className="text-body-lg leading-6.75 text-muted">
            <span className="md:block">
              The page you&apos;re looking for was moved, removed, or never existed.
            </span>{" "}
            <span className="md:block">
              Your bookings are safe — let&apos;s get you back on track.
            </span>
          </p>

          {/* Links to pages that are not built yet would preload a 404; see prefetchFor. */}
          <div className="flex flex-wrap justify-center gap-3.5 pt-2.5">
            <ButtonLink href={routes.home} prefetch={prefetchFor(routes.home)} size="xl">
              Go to homepage
            </ButtonLink>
            <ButtonLink
              href={routes.book}
              prefetch={prefetchFor(routes.book)}
              variant="outline-accent"
              size="xl"
            >
              Book a pick-up
            </ButtonLink>
          </div>

          <nav
            aria-labelledby="popular-pages"
            className="flex flex-wrap items-center justify-center gap-2.5 pt-4.5 text-body-sm leading-tight"
          >
            <p id="popular-pages" className="font-medium text-muted">
              Popular:
            </p>
            <ul className="flex flex-wrap items-center justify-center gap-2.5">
              {popularLinks.map(({ label, href }) => (
                <li key={href}>
                  <Link href={href} prefetch={prefetchFor(href)}>
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
        </div>
      </div>
    </SiteShell>
  );
}
