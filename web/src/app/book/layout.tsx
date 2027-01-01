import { isConfirmed, settings } from "@elite-cloak-room/config";
import { RequireAuth } from "@/components/auth/require-auth";
import { bookingMetadata, bookingText } from "@/content/booking";
import { calculatorItems } from "@/content/pricing";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { CheckoutHeader } from "./_flow/checkout-header";
import { bookingConfig } from "./_flow/config";
import { BookingSetupProvider } from "./_flow/config-context";
import { BookingSkeleton } from "./_flow/states";

/** Kept out of search results and of the sitemap, like every account page. */
export const metadata = pageMetadata({ ...bookingMetadata, path: routes.book, noindex: true });

/**
 * The booking flow (C1–C9): its own top bar instead of the site's navbar, and only for a logged-in
 * student (a visitor goes to /login?next=<this page>). The settings are read here, on the server,
 * and the flow gets only what it needs.
 */
export default function BookLayout({ children }: LayoutProps<"/book">) {
  const config = bookingConfig(settings, calculatorItems, isConfirmed("contact.whatsapp"));

  return (
    <BookingSetupProvider config={config} text={bookingText}>
      <CheckoutHeader />
      <main id="main-content" tabIndex={-1} className="flex-1 bg-subtle outline-none">
        <RequireAuth loading={<BookingSkeleton label={bookingText.checkingLogin} />}>
          {children}
        </RequireAuth>
      </main>
    </BookingSetupProvider>
  );
}
