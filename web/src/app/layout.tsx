import type { Metadata, Viewport } from "next";
import { connection } from "next/server";
import { AuthProvider } from "@/components/auth/auth-provider";
import { businessName, siteUrl } from "@/config/site";
import { lato } from "@/fonts";
import { isStaging } from "@/lib/staging";
import "./globals.css";

export const metadata: Metadata = {
  // Makes relative addresses in the metadata of every page absolute, such as Open Graph images.
  metadataBase: siteUrl,
  title: {
    default: businessName,
    template: `%s | ${businessName}`,
  },
  description: "Student luggage pick-up, storage and drop-off.",
  // The staging server is never indexed. Pages with metadata of their own get the same from
  // pageMetadata(); next.config.ts also sends X-Robots-Tag with every answer.
  ...(isStaging && { robots: { index: false, follow: false } }),
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
};

export default async function RootLayout({ children }: LayoutProps<"/">) {
  // Renders every page when it is requested, so that Next.js can put the nonce of the Content
  // Security Policy from src/proxy.ts on its scripts. A page built in advance has no nonce, and its
  // scripts would be blocked.
  await connection();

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
        {/* Renders the pages at once; only the parts that ask for the login state wait for it. */}
        <AuthProvider>{children}</AuthProvider>
      </body>
    </html>
  );
}
