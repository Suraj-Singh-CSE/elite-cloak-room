"use client";

import NextLink from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/cn";
import { isCurrentPage, mainNavigation, prefetchFor } from "@/lib/routes";

/** The main menu in the navbar on large screens. */
export function NavLinks({ className }: { className?: string }) {
  const pathname = usePathname();
  return (
    <nav aria-label="Main" className={className}>
      <ul className="flex gap-7.5">
        {mainNavigation.map(({ label, href }) => {
          const isCurrent = isCurrentPage(pathname, href);
          return (
            <li key={href}>
              <NextLink
                href={href}
                prefetch={prefetchFor(href)}
                aria-current={isCurrent ? "page" : undefined}
                className={cn(
                  "block py-3 text-body-sm leading-tight whitespace-nowrap transition-colors hover:text-coral",
                  isCurrent ? "font-bold text-coral" : "font-medium text-ink",
                )}
              >
                {label}
              </NextLink>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
