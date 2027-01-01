import { AccountLayout } from "@/components/auth/account-layout";
import { forgotPasswordMetadata, forgotPasswordText } from "@/content/login";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { safeNextPath } from "@/lib/safe-next-path";
import { ForgotPasswordFlow } from "./_parts/forgot-password-flow";

/** Kept out of search results and of the sitemap; links to it are still preloaded. */
export const metadata = pageMetadata({
  ...forgotPasswordMetadata,
  path: routes.forgotPassword,
  noindex: true,
});

/**
 * "Forgot password", D-B4 in Figma: 1 · number or email (2221:294), 2 · code (2221:404), 3 · new
 * password (2221:506), 4 · done (2221:614). `?next=` is checked here and carried to the login links.
 */
export default async function ForgotPasswordPage({
  searchParams,
}: PageProps<"/forgot-password">) {
  const { next } = await searchParams;
  const safeNext = typeof next === "string" ? safeNextPath(next, "") : "";

  return (
    <AccountLayout illustrationLabel={forgotPasswordText.illustration}>
      <ForgotPasswordFlow next={safeNext || undefined} />
    </AccountLayout>
  );
}
