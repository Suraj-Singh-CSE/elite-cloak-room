"use client";

import { useCallback, useState, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { routes } from "@/lib/routes";
import { LogoutRequestProvider } from "./auth-provider";
import { LogoutDialog } from "./logout-dialog";

/**
 * Makes every "Logout" inside it (the navbar's account menu and mobile menu) open the D18 pop-up
 * instead of logging out at once. After the logout it goes to the home page, also from a protected
 * page (RequireAuth does the same, instead of sending the visitor to the login).
 */
export function LogoutFlow({ children }: { children: ReactNode }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const requestLogout = useCallback(() => setOpen(true), []);
  const close = useCallback(() => setOpen(false), []);
  const loggedOut = useCallback(() => {
    setOpen(false);
    router.replace(routes.home);
  }, [router]);

  return (
    <LogoutRequestProvider onLogoutRequest={requestLogout}>
      {children}
      <LogoutDialog open={open} onClose={close} onLoggedOut={loggedOut} />
    </LogoutRequestProvider>
  );
}
