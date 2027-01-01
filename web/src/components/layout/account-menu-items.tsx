import NextLink from "next/link";
import { Icon, type IconName } from "@/components/ui/icon";
import { cn } from "@/lib/cn";
import { prefetchFor, routes } from "@/lib/routes";

export type NavbarUser = { name: string; phone: string };

export type AccountProps = {
  user: NavbarUser;
  /** Ends the session. It can be a server action. */
  onLogout: () => void | Promise<void>;
};

const links: { label: string; href: string; icon: IconName }[] = [
  { label: "My Bookings", href: routes.bookings, icon: "package" },
  { label: "Profile", href: routes.profile, icon: "user" },
  // TODO(Phase 4): move to "Change" on the profile page, with the pop-up.
  { label: "Change password", href: routes.accountPassword, icon: "lock" },
  { label: "Help & Support", href: routes.dashboardSupport, icon: "help" },
];

/** Name, phone number and account links, for the account menu and the mobile menu. */
export function AccountMenuItems({
  user,
  onLogout,
  roomy = false,
}: AccountProps & {
  /** Taller rows that line up with the edges, for the mobile menu. */
  roomy?: boolean;
}) {
  const rowClasses = cn(
    "flex w-full items-center gap-3 text-body-md leading-tight font-medium transition-colors focus-visible:-outline-offset-2",
    roomy ? "min-h-12" : "min-h-10.5 px-4 hover:bg-page",
  );

  return (
    <>
      <div className={cn("border-b border-divider pb-3 wrap-anywhere", !roomy && "px-4 pt-2.5")}>
        <p className="text-body-md leading-tight font-bold text-ink">{user.name}</p>
        <p className="mt-0.5 text-label leading-tight text-muted">{user.phone}</p>
      </div>
      <ul>
        {links.map(({ label, href, icon }) => (
          <li key={href}>
            <NextLink
              href={href}
              prefetch={prefetchFor(href)}
              className={cn(rowClasses, "text-navy")}
            >
              <Icon name={icon} size={18} className="text-muted" />
              {label}
            </NextLink>
          </li>
        ))}
        <li>
          <button
            type="button"
            onClick={() => void onLogout()}
            className={cn(rowClasses, "cursor-pointer text-error")}
          >
            <Icon name="log-out" size={18} />
            Logout
          </button>
        </li>
      </ul>
    </>
  );
}
