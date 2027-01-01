import { settings } from "@elite-cloak-room/config";
import { AccountLayout } from "@/components/auth/account-layout";
import { signUpMetadata, signUpText } from "@/content/sign-up";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { safeNextPath } from "@/lib/safe-next-path";
import { SignUpFlow } from "./_parts/sign-up-flow";

/** Kept out of search results and of the sitemap; links to it are still preloaded. */
export const metadata = pageMetadata({ ...signUpMetadata, path: routes.signUp, noindex: true });

/**
 * Sign-up, D-B1 in Figma: step 1 (2215:355), step 2 (2219:28) and step 3 (2217:28) on one page.
 * `?next=/book` is checked here and carried to "Welcome"; nothing else is read from the address.
 */
export default async function SignUpPage({ searchParams }: PageProps<"/sign-up">) {
  const { next } = await searchParams;
  const safeNext = typeof next === "string" ? safeNextPath(next, "") : "";

  return (
    <AccountLayout illustrationLabel={signUpText.illustration}>
      <SignUpFlow next={safeNext || undefined} referralEnabled={settings.features.referral} />
    </AccountLayout>
  );
}
