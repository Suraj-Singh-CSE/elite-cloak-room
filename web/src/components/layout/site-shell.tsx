import type { ReactNode } from "react";
import { LogoutFlow } from "@/components/auth/logout-flow";
import { cn } from "@/lib/cn";
import { Footer } from "./footer";
import { MenuSocialLinks } from "./menu-social-links";
import { SiteNavbar } from "./site-navbar";

export type SiteShellProps = {
  /**
   * Extra classes for <main>, such as a background that must reach the footer when the page is
   * shorter than the screen.
   */
  mainClassName?: string;
  children: ReactNode;
};

/**
 * Navbar (with the login state and the log-out pop-up), page content and footer of the public
 * website.
 */
export function SiteShell({ mainClassName, children }: SiteShellProps) {
  return (
    // "Logout" opens the D18 pop-up first.
    <LogoutFlow>
      <SiteNavbar socialLinks={<MenuSocialLinks />} />
      {/* Pages render inside this element, so they must not add their own <main>. */}
      <main id="main-content" tabIndex={-1} className={cn("flex-1 outline-none", mainClassName)}>
        {children}
      </main>
      <Footer />
    </LogoutFlow>
  );
}
