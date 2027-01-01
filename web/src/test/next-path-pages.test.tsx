import { render } from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import ForgotPasswordPage from "@/app/(site)/forgot-password/page";
import LoginPage from "@/app/(site)/login/page";
import SignUpPage from "@/app/(site)/sign-up/page";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, problem } from "@/test/fake-api";

/*
 * Part 2.9: every page that reads `?next=` refuses an address on another site, in every spelling an
 * open redirect has been known to use, before it reaches a link or the redirect after login. The
 * rules themselves are tested in lib/safe-next-path.test.ts; this checks that the pages use them.
 */

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/login" }));

const HOSTILE = [
  "//evil.example",
  "///evil.example",
  "/\\evil.example",
  "\\\\evil.example",
  "https://evil.example/book",
  "HTTPS://evil.example",
  "javascript:alert(document.domain)",
  "data:text/html,<script>alert(1)</script>",
  "/%2F%2Fevil.example",
  "/%252F%252Fevil.example",
  "/%5Cevil.example",
  "/%09/evil.example",
  "/\t/evil.example",
  "/／evil.example",
  "evil.example",
  "/login?next=//evil.example",
];

const PAGES = {
  login: LoginPage,
  "sign-up": SignUpPage,
  "forgot-password": ForgotPasswordPage,
} as const;

beforeEach(() => {
  resetClientForTests();
  vi.stubGlobal("BroadcastChannel", undefined);
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
});

test.each(Object.keys(PAGES).flatMap((page) => HOSTILE.map((next) => [page, next])))(
  "%s refuses next=%s",
  async (page, next) => {
    const Page = PAGES[page as keyof typeof PAGES];
    const { container, unmount } = render(
      <AuthProvider>
        {await Page({ searchParams: Promise.resolve({ next }), params: Promise.resolve({}) })}
      </AuthProvider>,
    );
    for (const link of container.querySelectorAll("a")) {
      const href = link.getAttribute("href") ?? "";
      // Every link stays on this site, and none carries the refused value.
      expect(href).toMatch(/^\/(?![/\\])/);
      expect(decodeURIComponent(href)).not.toMatch(/evil|javascript:|data:/i);
    }
    expect(container.innerHTML).not.toMatch(/evil\.example|javascript:|data:text/i);
    unmount();
  },
);
