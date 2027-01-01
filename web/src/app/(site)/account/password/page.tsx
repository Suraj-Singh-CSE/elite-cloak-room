import { accountPasswordMetadata } from "@/content/login";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { AccountPassword } from "./_parts/account-password";

/** Kept out of search results and of the sitemap. */
export const metadata = pageMetadata({
  ...accountPasswordMetadata,
  path: routes.accountPassword,
  noindex: true,
});

/**
 * TEMPORARY until the profile page (D16, Phase 4): opens "Change password" (D17) over a plain
 * "Login & security" card, for a logged-in student, from "Change password" in the account menu.
 * TODO(Phase 4): open ChangePasswordDialog from "Change" on the profile page, remove this page and
 * point the account menu there.
 */
export default function AccountPasswordPage() {
  return <AccountPassword />;
}
