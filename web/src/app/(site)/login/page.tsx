import { AccountLayout } from "@/components/auth/account-layout";
import { loginMetadata, loginText } from "@/content/login";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { safeNextPath } from "@/lib/safe-next-path";
import { LoginFlow } from "./_parts/login-flow";

/** Kept out of search results and of the sitemap; links to it are still preloaded. */
export const metadata = pageMetadata({
  ...loginMetadata,
  path: routes.login,
  noindex: true,
});

/** True for /book and the pages below it: the visitor came from "Book Now". */
function continuesBooking(path: string): boolean {
  const pathname = path.split(/[?#]/, 1)[0] ?? path;
  return pathname === routes.book || pathname.startsWith(`${routes.book}/`);
}

/**
 * Login, D-B2 in Figma: the password tab (2215:474), the code tab (2226:28) and its "Enter the
 * code" step (2226:144), and the banner when the visitor came from "Book Now" (2226:246).
 * `?next=/book` is checked here with safeNextPath; nothing else is read from the address.
 */
export default async function LoginPage({ searchParams }: PageProps<"/login">) {
  const { next } = await searchParams;
  const safeNext = typeof next === "string" ? safeNextPath(next, "") : "";

  return (
    <AccountLayout illustrationLabel={loginText.illustration}>
      <LoginFlow
        next={safeNext || undefined}
        booking={safeNext !== "" && continuesBooking(safeNext)}
      />
    </AccountLayout>
  );
}
