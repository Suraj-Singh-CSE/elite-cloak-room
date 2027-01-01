import { landingMetadata } from "@/content/landing";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { LandingContent } from "./_landing/landing-content";

export const metadata = pageMetadata({
  description: landingMetadata.description,
  path: routes.home,
});

/** The home page: "Landing — final (v2)" in Figma (frame 2081:1428). */
export default function HomePage() {
  return <LandingContent />;
}
