import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, problem, tokens } from "@/test/fake-api";
import WelcomePage, { metadata } from "./page";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/welcome" }));

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  // jsdom does not have the methods of <dialog>.
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    this.removeAttribute("open");
  };
  window.history.replaceState(null, "", "/welcome");
});

afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

function signedIn() {
  fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("t"),
    "GET /api/v1/me": () => json(200, me),
  });
}

async function renderPage(searchParams: Record<string, string>) {
  const page = await WelcomePage({
    searchParams: Promise.resolve(searchParams),
    params: Promise.resolve({}),
  });
  render(<AuthProvider>{page}</AuthProvider>);
}

test("welcome is kept out of search results", () => {
  expect(metadata.robots).toEqual({ index: false, follow: true });
});

test("greets the student by first name and continues the booking from next", async () => {
  signedIn();
  await renderPage({ next: "/book" });
  const dialog = screen.getByRole("dialog");
  expect(dialog).toHaveAttribute("open");
  expect(
    await within(dialog).findByRole("heading", { name: "Welcome, Rahul!" }),
  ).toBeInTheDocument();
  expect(dialog).toHaveAccessibleName("Welcome, Rahul!");
  expect(within(dialog).getByRole("link", { name: "Continue booking" })).toHaveAttribute(
    "href",
    "/book",
  );
  expect(within(dialog).queryByText("Go to my dashboard")).not.toBeInTheDocument();
});

test("without next, or with an unsafe one, it leads to the home page", async () => {
  signedIn();
  await renderPage({ next: "https://evil.example" });
  const link = await screen.findByRole("link", { name: "Continue" });
  expect(link).toHaveAttribute("href", "/");
});

test("Escape goes on like the button", async () => {
  signedIn();
  await renderPage({ next: "/pricing" });
  await screen.findByRole("heading", { name: "Welcome, Rahul!" });
  screen.getByRole("dialog").dispatchEvent(new Event("cancel", { cancelable: true }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/pricing"));
});

test("a visitor who is not logged in is sent to the login", async () => {
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
  await renderPage({});
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login?next=/welcome"));
  expect(screen.queryByRole("heading", { name: /Welcome/ })).not.toBeInTheDocument();
});
