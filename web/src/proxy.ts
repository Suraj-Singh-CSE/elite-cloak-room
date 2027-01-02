import { NextResponse, type NextRequest } from "next/server";
import { apiOrigin } from "@/lib/api/config";
import { contentSecurityPolicy, createNonce } from "@/lib/content-security-policy";

/**
 * Adds the Content Security Policy to every page, with a new nonce. Next.js reads the nonce from
 * the request's copy of the header while it renders the page, which is why every page is rendered
 * when it is requested (see `connection()` in app/layout.tsx). The other security headers are in
 * next.config.ts.
 */
export function proxy(request: NextRequest) {
  const policy = contentSecurityPolicy({
    nonce: createNonce(),
    isDevelopment: process.env.NODE_ENV === "development",
    apiOrigin,
  });

  const requestHeaders = new Headers(request.headers);
  requestHeaders.set("Content-Security-Policy", policy);

  const response = NextResponse.next({ request: { headers: requestHeaders } });
  response.headers.set("Content-Security-Policy", policy);
  return response;
}

export const config = {
  matcher: [
    {
      // Not for files that are not pages: scripts, styles, images, fonts, robots.txt, the sitemap and
      // the link preview image. Preloads carry no page either. Nor for /api/, which is the API's,
      // with its own headers (src/app/api/[...path]/route.ts).
      source:
        "/((?!api/|_next/static|_next/image|favicon.ico|robots.txt|sitemap.xml|opengraph-image|illustrations/).*)",
      missing: [
        { type: "header", key: "next-router-prefetch" },
        { type: "header", key: "purpose", value: "prefetch" },
      ],
    },
  ],
};
