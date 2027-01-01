import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, noContent, problem, tokens } from "@/test/fake-api";
import AccountPasswordPage, { metadata } from "./page";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    this.removeAttribute("open");
  };
  window.history.replaceState(null, "", "/account/password");
});

afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

test("the temporary page is kept out of search results", () => {
  expect(metadata.robots).toEqual({ index: false, follow: true });
  expect(metadata.alternates?.canonical).toMatch(/\/account\/password$/);
});

test("a visitor is sent to the login, and comes back here afterwards", async () => {
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
  render(
    <AuthProvider>
      <AccountPasswordPage />
    </AuthProvider>,
  );
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login?next=/account/password"));
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
});

test("a student gets the pop-up open, and the D17 toast after a change", async () => {
  fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("t"),
    "GET /api/v1/me": () => json(200, me),
    "POST /api/v1/account/password": noContent,
  });
  const user = userEvent.setup();
  render(
    <AuthProvider>
      <AccountPasswordPage />
    </AuthProvider>,
  );
  const dialog = await screen.findByRole("dialog", { name: "Change password" });
  expect(dialog).toHaveAttribute("open");
  await user.type(within(dialog).getByLabelText("Current password"), "Old-secret1");
  await user.type(within(dialog).getByLabelText("New password"), "New-secret22");
  await user.type(within(dialog).getByLabelText("Confirm new password"), "New-secret22");
  await user.click(within(dialog).getByRole("button", { name: "Update password" }));

  expect(
    await screen.findByText("Password updated. Other devices were logged out."),
  ).toBeInTheDocument();
  expect(dialog).not.toHaveAttribute("open");
  // The card behind it opens the pop-up again.
  await user.click(screen.getByRole("button", { name: "Change" }));
  expect(dialog).toHaveAttribute("open");
});
