import { welcomeMetadata } from "@/content/sign-up";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { safeNextPath } from "@/lib/safe-next-path";
import { LandingContent } from "../_landing/landing-content";
import { WelcomeDialog } from "./_parts/welcome-dialog";

/** Kept out of search results and of the sitemap. */
export const metadata = pageMetadata({ ...welcomeMetadata, path: routes.welcome, noindex: true });

/**
 * "Welcome after sign-up", D-B7 in Figma (2227:100): a pop-up over the home page, for a student who
 * has just made an account. `?next=/book` (carried from "Book Now") is checked with safeNextPath;
 * without it, or when it is refused, the pop-up leads to the home page.
 */
export default async function WelcomePage({ searchParams }: PageProps<"/welcome">) {
  const { next } = await searchParams;
  const safeNext = typeof next === "string" ? safeNextPath(next, "") : "";
  // TODO(Phase 4): lead to routes.dashboard when there is no next, once the dashboard exists.
  const target = safeNext || routes.home;
  const targetPath = target.split(/[?#]/, 1)[0] ?? target;
  const isBooking = targetPath === routes.book || targetPath.startsWith(`${routes.book}/`);

  return (
    <>
      <LandingContent />
      <WelcomeDialog target={target} isBooking={isBooking} />
    </>
  );
}
