import { useState } from "react";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, noContent, problem, tokens, type Handler } from "@/test/fake-api";
import { AuthProvider } from "./auth-provider";
import { ChangePasswordDialog } from "./change-password-dialog";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const CHANGE = "POST /api/v1/account/password";
const current = "Old-secret1";
const next = "New-secret22";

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

function api(change: Handler = noContent) {
  return fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("t"),
    "GET /api/v1/me": () => json(200, me),
    "POST /api/v1/auth/logout": noContent,
    [CHANGE]: change,
  });
}

const onChanged = vi.fn();

function Harness() {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>
        Change
      </button>
      <ChangePasswordDialog open={open} onClose={() => setOpen(false)} onChanged={onChanged} />
    </>
  );
}

type User = ReturnType<typeof userEvent.setup>;

async function open(user: User) {
  render(
    <AuthProvider>
      <Harness />
    </AuthProvider>,
  );
  await user.click(screen.getByRole("button", { name: "Change" }));
  return screen.getByRole("dialog", { name: "Change password" });
}

async function fill(user: User, dialog: HTMLElement, values = { current, next, confirm: next }) {
  if (values.current)
    await user.type(within(dialog).getByLabelText("Current password"), values.current);
  if (values.next) await user.type(within(dialog).getByLabelText("New password"), values.next);
  if (values.confirm)
    await user.type(within(dialog).getByLabelText("Confirm new password"), values.confirm);
  await user.click(within(dialog).getByRole("button", { name: "Update password" }));
}

beforeEach(() => onChanged.mockReset());

test("opens with the focus on the current password; Escape closes it and gives the focus back", async () => {
  api();
  const user = userEvent.setup();
  const dialog = await open(user);
  expect(dialog).toHaveAttribute("open");
  expect(within(dialog).getByLabelText("Current password")).toHaveFocus();

  dialog.dispatchEvent(new Event("cancel", { cancelable: true }));
  await waitFor(() => expect(dialog).not.toHaveAttribute("open"));
  expect(screen.getByRole("button", { name: "Change" })).toHaveFocus();
});

test("Cancel and the close button close it too", async () => {
  api();
  const user = userEvent.setup();
  const dialog = await open(user);
  await user.click(within(dialog).getByRole("button", { name: "Cancel" }));
  expect(dialog).not.toHaveAttribute("open");
  await user.click(screen.getByRole("button", { name: "Change" }));
  await user.click(within(dialog).getByRole("button", { name: "Close" }));
  expect(dialog).not.toHaveAttribute("open");
  expect(screen.getByRole("button", { name: "Change" })).toHaveFocus();
});

test("a change that works closes the pop-up, says so, and forgets the passwords", async () => {
  const calls = api();
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);

  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce());
  expect(dialog).not.toHaveAttribute("open");
  const [call] = calls.callsTo(CHANGE);
  expect(call?.body).toEqual({ currentPassword: current, newPassword: next });
  expect(call?.authorization).toBe("Bearer t");
  expect(document.body.innerHTML).not.toContain(next);
  expect(document.body.innerHTML).not.toContain(current);
});

test("the checklist, the strength and the match follow what is typed", async () => {
  api();
  const user = userEvent.setup();
  const dialog = await open(user);
  await user.type(within(dialog).getByLabelText("Current password"), current);
  await user.type(within(dialog).getByLabelText("New password"), current);
  expect(
    within(dialog).getByText("Not the same as your old password").parentElement,
  ).toHaveTextContent("not yet");
  await user.type(within(dialog).getByLabelText("New password"), "!x");
  expect(
    within(dialog).getByText("Not the same as your old password").parentElement,
  ).toHaveTextContent("done");
  expect(within(dialog).getByText("Strong")).toBeInTheDocument();
  await user.type(within(dialog).getByLabelText("Confirm new password"), `${current}!x`);
  expect(within(dialog).getByText("Passwords match")).toBeInTheDocument();
});

test("problems found in the browser are shown before anything is sent", async () => {
  const calls = api();
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog, { current: "", next: "short", confirm: "other" });
  expect(within(dialog).getByText("Enter your current password.")).toBeInTheDocument();
  expect(
    within(dialog).getByText("Your new password doesn't meet the rules below."),
  ).toBeInTheDocument();
  expect(within(dialog).getByText("Passwords don't match.")).toBeInTheDocument();
  expect(within(dialog).getByLabelText("Current password")).toHaveFocus();
  expect(calls.callsTo(CHANGE)).toHaveLength(0);
});

test("a wrong current password is marked on its field", async () => {
  api(() => problem(400, { reason: "current-password-wrong" }));
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);
  expect(
    await within(dialog).findByText("Your current password is incorrect."),
  ).toBeInTheDocument();
  expect(within(dialog).getByLabelText("Current password")).toHaveFocus();
  expect(within(dialog).getByLabelText("Current password")).toHaveValue("");
  expect(onChanged).not.toHaveBeenCalled();
});

test("an account without a password is sent to Forgot password", async () => {
  api(() => problem(409, { reason: "no-password" }));
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);
  const alert = await within(dialog).findByRole("alert");
  expect(alert).toHaveTextContent("Your account has no password yet.");
  expect(within(alert).getByRole("link", { name: "Set one with phone OTP" })).toHaveAttribute(
    "href",
    "/forgot-password",
  );
  expect(
    within(dialog).getByRole("link", { name: /Forgot your current password/ }),
  ).toHaveAttribute("href", "/forgot-password");
});

test("broken rules from the API are listed under the new password", async () => {
  api(() =>
    problem(422, {
      reason: "password-rules",
      problems: [{ reason: "same-as-old", rule: "NOT_OLD", message: "x" }],
    }),
  );
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);
  expect(
    await within(dialog).findByText("Choose a password different from your current one."),
  ).toBeInTheDocument();
  expect(within(dialog).getByLabelText("New password")).toHaveFocus();
});

test("too many attempts count down and block the button", async () => {
  api(() => problem(429, { reason: "too-many-attempts", retryAfter: 300 }));
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);
  expect(await within(dialog).findByRole("alert")).toHaveTextContent("try again in 5 minutes");
  expect(within(dialog).getByRole("button", { name: "Update password" })).toBeDisabled();
});

test("a password changed meanwhile asks to try again", async () => {
  api(() => problem(409, { reason: "password-changed-meanwhile" }));
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);
  expect(await within(dialog).findByRole("alert")).toHaveTextContent(
    "Your password was just changed. Please try again.",
  );
  expect(dialog).toHaveAttribute("open");
});

test("a login that has ended logs out here and goes to the login, coming back afterwards", async () => {
  const calls = api(() => problem(401, { reason: "login-ended" }));
  const user = userEvent.setup();
  const dialog = await open(user);
  await fill(user, dialog);
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login?next=/account/password"));
  expect(calls.callsTo("POST /api/v1/auth/logout")).toHaveLength(1);
});
