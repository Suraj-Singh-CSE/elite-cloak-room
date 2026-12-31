import type { Metadata, Viewport } from "next";
import { businessName, siteUrl } from "@/config/site";
import { lato } from "@/fonts";
import "./globals.css";

export const metadata: Metadata = {
  // Makes relative addresses in the metadata of every page absolute, such as Open Graph images.
  metadataBase: siteUrl,
  title: {
    default: businessName,
    template: `%s | ${businessName}`,
  },
  description: "Student luggage pick-up, storage and drop-off.",
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en-IN" className={lato.variable}>
      <body className="flex min-h-dvh flex-col text-ink antialiased">
        <a
          href="#main-content"
          className="sr-only focus:not-sr-only focus:absolute focus:top-4 focus:left-4 focus:bg-white focus:p-3 focus:underline"
        >
          Skip to main content
        </a>
        {/* Each layout below this one must have a <main id="main-content" tabIndex={-1}>. */}
        {children}
      </body>
    </html>
  );
}
