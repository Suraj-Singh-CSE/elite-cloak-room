import NextLink from "next/link";
import { Link } from "@/components/ui/link";
import { cn } from "@/lib/cn";
import { policies, type PolicySlug } from "@/lib/policies/policy-list";
import { prefetchFor, routes } from "@/lib/routes";

/** The grey menu beside a policy, with a link to support below it. */
export function PolicyMenu({ current }: { current: PolicySlug }) {
  return (
    <div className="flex w-full shrink-0 flex-col gap-1 rounded-2xl bg-page p-3 lg:w-75">
      <nav aria-label="Policies">
        <ul className="flex flex-col gap-1">
          {policies.map(({ slug, label, href }) => {
            const isCurrent = slug === current;
            return (
              <li key={slug}>
                <NextLink
                  href={href}
                  prefetch={prefetchFor(href)}
                  aria-current={isCurrent ? "page" : undefined}
                  className={cn(
                    "flex items-center gap-3 rounded-md px-4 py-3.5 text-body-md leading-tight transition-colors",
                    isCurrent
                      ? "bg-white font-bold text-navy"
                      : "font-medium text-muted hover:bg-white hover:text-navy",
                  )}
                >
                  <span
                    aria-hidden="true"
                    className={cn("h-5 w-1 shrink-0 rounded-full", isCurrent && "bg-coral")}
                  />
                  {label}
                </NextLink>
              </li>
            );
          })}
        </ul>
      </nav>
      <div className="flex flex-col items-start gap-1 px-4 pt-4 pb-2">
        <p className="text-label leading-tight font-medium text-muted">Questions about a policy?</p>
        <Link
          href={routes.support}
          prefetch={prefetchFor(routes.support)}
          className="text-body-sm leading-tight"
        >
          Contact support →
        </Link>
      </div>
    </div>
  );
}
