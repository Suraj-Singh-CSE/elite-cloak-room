import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test, vi } from "vitest";
import { Navbar } from "./navbar";

const navigation = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({ usePathname: () => navigation.pathname }));

const user = { name: "Rahul Sharma", phone: "+91 98765 43210" };
const menuButton = () => screen.getByRole("button", { name: "Rahul, account menu" });
const profileLink = () => screen.queryByRole("link", { name: "Profile" });

beforeEach(() => {
  // jsdom does not have the methods of <dialog>. The mobile menu is checked in a real browser.
  HTMLDialogElement.prototype.close = vi.fn();
  navigation.pathname = "/";
});

test("only the current page's link is marked", () => {
  navigation.pathname = "/pricing";
  render(<Navbar socialLinks={null} />);
  const links = within(screen.getByRole("navigation", { name: "Main" })).getAllByRole("link");
  const current = links.filter((link) => link.getAttribute("aria-current") === "page");
  expect(current.map((link) => link.textContent)).toEqual(["Pricing"]);
});

test("a visitor sees the login link and no account menu or bell", () => {
  render(<Navbar socialLinks={null} notificationCount={3} />);
  expect(screen.getByRole("link", { name: "Login / Sign up" })).toHaveAttribute("href", "/login");
  expect(screen.queryByRole("button", { name: /account menu/ })).not.toBeInTheDocument();
  expect(screen.queryByRole("link", { name: /Notifications/ })).not.toBeInTheDocument();
});

test("Escape closes the account menu and returns the focus to its button", async () => {
  render(<Navbar socialLinks={null} account={{ user, onLogout: vi.fn() }} />);
  expect(menuButton()).toHaveAttribute("aria-expanded", "false");
  expect(profileLink()).not.toBeInTheDocument();

  // The logo and five menu links come before the account button.
  for (let i = 0; i < 7; i++) await userEvent.tab();
  expect(menuButton()).toHaveFocus();
  await userEvent.keyboard("{Enter}");
  expect(menuButton()).toHaveAttribute("aria-expanded", "true");
  await userEvent.tab();
  expect(screen.getByRole("link", { name: "My Bookings" })).toHaveFocus();

  await userEvent.keyboard("{Escape}");
  expect(profileLink()).not.toBeInTheDocument();
  expect(menuButton()).toHaveFocus();
});

test("the account menu closes on an outside click, when the focus leaves and on a new page", async () => {
  const { rerender } = render(<Navbar socialLinks={null} account={{ user, onLogout: vi.fn() }} />);
  await userEvent.click(menuButton());
  expect(profileLink()).toBeInTheDocument();
  await userEvent.click(document.body);
  expect(profileLink()).not.toBeInTheDocument();

  await userEvent.click(menuButton());
  await userEvent.tab({ shift: true });
  expect(profileLink()).not.toBeInTheDocument();

  await userEvent.click(menuButton());
  navigation.pathname = "/pricing";
  rerender(<Navbar socialLinks={null} account={{ user, onLogout: vi.fn() }} />);
  expect(profileLink()).not.toBeInTheDocument();
});

test("Logout is a button that calls the handler and closes the menu", async () => {
  const onLogout = vi.fn();
  render(<Navbar socialLinks={null} account={{ user, onLogout }} />);
  await userEvent.click(menuButton());
  await userEvent.click(screen.getByRole("button", { name: "Logout" }));
  expect(onLogout).toHaveBeenCalledOnce();
  expect(profileLink()).not.toBeInTheDocument();
});

test.each([
  [0, "Notifications", ""],
  [3, "Notifications, 3 unread", "3"],
  [12, "Notifications, 12 unread", "9+"],
])("with %i unread, the bell is named %j and shows %j", (count, name, text) => {
  render(<Navbar socialLinks={null} account={{ user, onLogout: vi.fn() }} notificationCount={count} />);
  expect(screen.getByRole("link", { name }).textContent).toBe(text);
});
