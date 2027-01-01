"use client";

import type { ComponentProps } from "react";
import NextLink from "next/link";
import { prefetchFor } from "@/lib/routes";
import { hrefForVisitor } from "@/lib/auth-links";
import { useAuth } from "./auth-provider";

/**
 * A NextLink to a page that needs a login, such as "Book Now" (/book). A visitor, and anyone while
 * the login is still being checked, goes to `/login?next=/book`; a logged-in student goes straight
 * to the page. `ButtonLink` and `Link` use it by themselves for these addresses.
 */
export function AuthAwareLink({ href, prefetch, ...props }: ComponentProps<typeof NextLink>) {
  const { status } = useAuth();
  const target = status === "signed-in" || typeof href !== "string" ? href : hrefForVisitor(href);
  return (
    <NextLink
      {...props}
      href={target}
      prefetch={target === href && prefetch !== undefined ? prefetch : prefetchFor(target)}
    />
  );
}
