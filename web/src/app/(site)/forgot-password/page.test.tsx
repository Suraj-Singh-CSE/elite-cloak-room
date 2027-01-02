import { render, screen } from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, problem } from "@/test/fake-api";
import ForgotPasswordPage, { metadata } from "./page";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
}));

beforeEach(() => {
  resetClientForTests();
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
});

async function renderPage(searchParams: Record<string, string | string[]>) {
  render(
    await ForgotPasswordPage({
      searchParams: Promise.resolve(searchParams),
      params: Promise.resolve({}),
    }),
  );
}

test("forgot password is kept out of search results", () => {
  expect(metadata.robots).toEqual({ index: false, follow: true });
  expect(metadata.title).toBe("Forgot password");
  expect(metadata.alternates?.canonical).toMatch(/\/forgot-password$/);
});

test("a safe next is kept on the way back to the login, an unsafe one dropped", async () => {
  await renderPage({ next: "/book" });
  expect(screen.getByRole("link", { name: "Back to login" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
});

test("an unsafe next is dropped", async () => {
  await renderPage({ next: "//evil.example" });
  expect(screen.getByRole("link", { name: "Back to login" })).toHaveAttribute("href", "/login");
  expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
});

test("the illustration side shows the login picture", async () => {
  await renderPage({});
  expect(screen.getByRole("img", { name: /riding a bicycle/ })).toHaveAttribute(
    "src",
    "/illustrations/account-login.webp",
  );
});
