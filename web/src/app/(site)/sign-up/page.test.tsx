import { render, screen } from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, problem } from "@/test/fake-api";
import SignUpPage, { metadata } from "./page";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
}));

beforeEach(() => {
  resetClientForTests();
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
});

async function renderPage(searchParams: Record<string, string | string[]>) {
  render(
    await SignUpPage({ searchParams: Promise.resolve(searchParams), params: Promise.resolve({}) }),
  );
}

test("sign-up is kept out of search results", () => {
  expect(metadata.robots).toEqual({ index: false, follow: true });
  expect(metadata.title).toBe("Sign up");
  expect(metadata.alternates?.canonical).toMatch(/\/sign-up$/);
});

test("a safe next is carried to the login link", async () => {
  await renderPage({ next: "/book" });
  expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Create your account");
  expect(screen.getByRole("link", { name: "Login" })).toHaveAttribute("href", "/login?next=/book");
});

test.each([
  ["//evil.example"],
  ["https://evil.example/book"],
  ["/%2F%2Fevil.example"],
  ["/\\evil.example"],
  ["/sign-up"],
])("the unsafe next %j is dropped", async (next) => {
  await renderPage({ next });
  expect(screen.getByRole("link", { name: "Login" })).toHaveAttribute("href", "/login");
});

test("a repeated next is dropped", async () => {
  await renderPage({ next: ["/book", "//evil.example"] });
  expect(screen.getByRole("link", { name: "Login" })).toHaveAttribute("href", "/login");
});

test("the illustration side shows the sign-up picture and the page has one h1", async () => {
  await renderPage({});
  expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  const picture = screen.getByRole("img", {
    name: "A student unlocking their account safely on a phone",
  });
  expect(picture.tagName).toBe("IMG");
  expect(picture).toHaveAttribute("src", "/illustrations/account-sign-up.webp");
  expect(picture).toHaveAttribute("width", "710");
  expect(picture).toHaveAttribute("height", "702");
  expect(picture).toHaveAttribute("loading", "lazy");
});
