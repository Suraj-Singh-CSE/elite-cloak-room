"use client";

import { useEffect, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { routes } from "@/lib/routes";
import { loginHref } from "@/lib/safe-next-path";
import { AuthLoading } from "./auth-loading";
import { useAuth } from "./auth-provider";

/**
 * Shows its children only to a logged-in student. While the login is checked it shows
 * `AuthLoading`; a visitor is sent to `/login?next=<this page>`, so the login page can bring them
 * back (only to a path on this site: see safeNextPath). After the student logs out in this tab (D18),
 * it leads to the home page instead. Wrap the content of every page that needs a login, such as the
 * dashboard and the booking flow. The API still checks every call itself.
 */
export function RequireAuth({ children, loading }: { children: ReactNode; loading?: ReactNode }) {
  const { status, loggedOutHere } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (status !== "signed-out") return;
    if (loggedOutHere) {
      router.replace(routes.home);
      return;
    }
    const { pathname, search } = window.location;
    router.replace(loginHref(`${pathname}${search}`));
  }, [status, loggedOutHere, router]);

  if (status === "signed-in") return <>{children}</>;
  return <>{loading ?? <AuthLoading />}</>;
}
