import type { ReactNode } from "react";
import { Footer } from "./footer";
import { MenuSocialLinks } from "./menu-social-links";
import { Navbar } from "./navbar";

/** Navbar, page content and footer of the public website. */
export function SiteShell({ children }: { children: ReactNode }) {
  return (
    <>
      <Navbar socialLinks={<MenuSocialLinks />} />
      {/* Pages render inside this element, so they must not add their own <main>. */}
      <main id="main-content" tabIndex={-1} className="flex-1 outline-none">
        {children}
      </main>
      <Footer />
    </>
  );
}
