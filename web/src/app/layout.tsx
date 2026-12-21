import type { Metadata, Viewport } from "next";
import { lato } from "@/fonts";
import "./globals.css";

export const metadata: Metadata = {
  title: {
    default: "Elite Cloak Room",
    template: "%s | Elite Cloak Room",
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
        {/* Pages render inside this element, so they must not add their own <main>. */}
        <main id="main-content" tabIndex={-1} className="flex-1 p-6 outline-none">
          {children}
        </main>
      </body>
    </html>
  );
}
