import type { Metadata } from "next";
import { bookingPayText } from "@/content/booking-pay";
import { ConfirmedRoute } from "../../_steps/confirmation";

/** Only the title changes; `noindex` comes from app/book/layout.tsx. */
export const metadata: Metadata = { title: bookingPayText.confirmedPageTitle };

/**
 * C6 · Booking confirmed, /book/<id>/confirmed (part 3.7). Like every address below /book, it is
 * `noindex` (app/book/layout.tsx) and not in the sitemap.
 */
export default function BookingConfirmedPage() {
  return <ConfirmedRoute />;
}
