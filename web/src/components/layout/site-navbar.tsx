"use client";

import type { ReactNode } from "react";
import { useAuth, useLogoutRequest } from "@/components/auth/auth-provider";
import { Navbar, type NavbarProps } from "./navbar";

/**
 * "+91********10" as "+91 ***** ***10", grouped like the design's "+91 98765 43210". The API never
 * sends the whole number.
 */
export function formatMaskedPhone(phoneMasked: string): string {
  const match = /^\+91([0-9*]{10})$/.exec(phoneMasked);
  if (!match) return phoneMasked;
  const national = match[1]!;
  return `+91 ${national.slice(0, 5)} ${national.slice(5)}`;
}

export type SiteNavbarProps = Omit<NavbarProps, "account" | "accountPending"> & {
  socialLinks: ReactNode;
  /**
   * What "Logout" does. Default: the nearest LogoutRequestProvider's handler, or `logout()` at once.
   */
  onLogoutRequest?: () => void | Promise<void>;
};

/**
 * The navbar with the login state (D-B6): "Login / Sign up" for visitors, and for a logged-in
 * student the account chip (initials and first name) with the account menu and "Logout".
 */
export function SiteNavbar({ onLogoutRequest, ...props }: SiteNavbarProps) {
  const auth = useAuth();
  const requestLogout = useLogoutRequest();
  const account =
    auth.status === "signed-in"
      ? {
          user: { name: auth.user.fullName, phone: formatMaskedPhone(auth.user.phoneMasked) },
          onLogout: onLogoutRequest ?? requestLogout,
        }
      : undefined;
  return <Navbar {...props} account={account} accountPending={auth.status === "loading"} />;
}
