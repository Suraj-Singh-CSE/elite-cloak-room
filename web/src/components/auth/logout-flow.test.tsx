import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { SiteNavbar } from "@/components/layout/site-navbar";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, noContent, problem, tokens, type Handler } from "@/test/fake-api";
import { AuthProvider } from "./auth-provider";
import { LogoutFlow } from "./logout-flow";
import { RequireAuth } from "./require-auth";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/account" }));

const LOGOUT = "POST /api/v1/auth/logout";
const LOGOUT_ALL = "POST /api/v1/auth/logout-all";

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
  window.history.replaceState(null, "", "/account/password");
});

afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

function api(overrides: Record<string, Handler> = {}) {
  return fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("t"),
    "GET /api/v1/me": () => json(200, me),
    [LOGOUT]: noContent,
    [LOGOUT_ALL]: noContent,
    ...overrides,
  });
}

function renderPage() {
  return render(
    <AuthProvider>
      <LogoutFlow>
        <SiteNavbar socialLinks={null} />
        <RequireAuth>
          <p>Protected content</p>
        </RequireAuth>
      </LogoutFlow>
    </AuthProvider>,
  );
}

type User = ReturnType<typeof userEvent.setup>;

async function openPopup(user: User) {
  await user.click(await screen.findByRole("button", { name: "Rahul, account menu" }));
  const logout = screen.getAllByRole("button", { name: "Logout" })[0]!;
  await user.click(logout);
  const dialog = screen.getByRole("dialog", { name: "Log out of Elite Cloak Room?" });
  expect(dialog).toHaveAttribute("open");
  return { dialog, logout };
}

test("Logout in the menu asks first (D18); Stay logged in closes it and ends nothing", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderPage();
  const { dialog } = await openPopup(user);
  expect(dialog).toHaveAccessibleDescription(/Your bookings and stored items stay safe/);
  expect(within(dialog).getByRole("button", { name: "Stay logged in" })).toHaveFocus();
  expect(
    within(dialog).getByRole("checkbox", { name: /Log out from all devices/ }),
  ).not.toBeChecked();

  await user.click(within(dialog).getByRole("button", { name: "Stay logged in" }));
  expect(dialog).not.toHaveAttribute("open");
  expect(calls.callsTo(LOGOUT)).toHaveLength(0);
  expect(screen.getByText("Protected content")).toBeInTheDocument();
});

test("Escape closes it too, and the focus goes back to the menu", async () => {
  api();
  const user = userEvent.setup();
  renderPage();
  const chip = await screen.findByRole("button", { name: "Rahul, account menu" });
  const { dialog } = await openPopup(user);
  dialog.dispatchEvent(new Event("cancel", { cancelable: true }));
  await waitFor(() => expect(dialog).not.toHaveAttribute("open"));
  // The menu item that opened it is hidden with the menu: the focus goes to the menu's button.
  expect(chip).toHaveFocus();
});

test("Log out ends this login and goes to the home page, even from a protected page", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderPage();
  const { dialog } = await openPopup(user);
  await user.click(within(dialog).getByRole("button", { name: "Log out" }));

  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  expect(calls.callsTo(LOGOUT)).toHaveLength(1);
  expect(calls.callsTo(LOGOUT_ALL)).toHaveLength(0);
  // RequireAuth does not send the student to the login after a logout of their own.
  expect(router.replace).not.toHaveBeenCalledWith(expect.stringContaining("/login"));
  expect(screen.queryByText("Protected content")).not.toBeInTheDocument();
});

test("with the box ticked it logs out every device", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderPage();
  const { dialog } = await openPopup(user);
  await user.click(within(dialog).getByRole("checkbox", { name: /Log out from all devices/ }));
  await user.click(within(dialog).getByRole("button", { name: "Log out" }));

  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  expect(calls.callsTo(LOGOUT_ALL)).toHaveLength(1);
  expect(calls.callsTo(LOGOUT_ALL)[0]?.authorization).toBe("Bearer t");
  expect(calls.callsTo(LOGOUT)).toHaveLength(0);
});

test("if logging out everywhere fails, it says so and the student stays logged in", async () => {
  api({ [LOGOUT_ALL]: () => problem(503) });
  const user = userEvent.setup();
  renderPage();
  const { dialog } = await openPopup(user);
  await user.click(within(dialog).getByRole("checkbox", { name: /Log out from all devices/ }));
  await user.click(within(dialog).getByRole("button", { name: "Log out" }));

  expect(await within(dialog).findByRole("alert")).toHaveTextContent(
    "This isn't available right now. Try again in a minute.",
  );
  expect(dialog).toHaveAttribute("open");
  expect(router.replace).not.toHaveBeenCalled();
  expect(screen.getByText("Protected content")).toBeInTheDocument();
});

test("a visitor who was never logged in is still sent to the login by RequireAuth", async () => {
  api({ "POST /api/v1/auth/refresh": () => problem(401) });
  renderPage();
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login?next=/account/password"));
});
