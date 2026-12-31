import NextLink from "next/link";
import { Icon } from "@/components/ui/icon";
import { prefetchFor, routes } from "@/lib/routes";

/** Round bell with the number of unread notifications. */
export function NotificationLink({ count }: { count: number }) {
  return (
    <NextLink
      href={routes.notifications}
      prefetch={prefetchFor(routes.notifications)}
      aria-label={count > 0 ? `Notifications, ${count} unread` : "Notifications"}
      className="relative flex size-11 shrink-0 items-center justify-center rounded-full border border-line bg-white text-navy transition-colors hover:bg-page"
    >
      <Icon name="bell" size={20} />
      {count > 0 && (
        <span className="absolute -top-0.75 left-6.75 flex h-4.5 min-w-4.5 items-center justify-center rounded-full border-2 border-white bg-coral px-0.5 text-micro font-bold text-white">
          {count > 9 ? "9+" : count}
        </span>
      )}
    </NextLink>
  );
}
