import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, test, vi } from "vitest";
import { Button, ButtonLink } from "./button";

test("a button does not submit its form unless asked to", () => {
  render(<Button>Continue</Button>);
  expect(screen.getByRole("button", { name: "Continue" })).toHaveAttribute("type", "button");
});

test("a loading button blocks clicks and keeps its name", async () => {
  const onClick = vi.fn();
  render(
    <Button loading onClick={onClick}>
      Pay ₹858
    </Button>,
  );
  const button = screen.getByRole("button", { name: "Pay ₹858" });
  await userEvent.click(button);
  expect(onClick).not.toHaveBeenCalled();
  expect(button).toBeDisabled();
  expect(button).toHaveAttribute("aria-busy", "true");
});

test("the loading text replaces the name only while loading", () => {
  const { rerender } = render(<Button loadingText="Signing you in…">Login</Button>);
  expect(screen.getByRole("button", { name: "Login" })).toBeEnabled();
  rerender(
    <Button loading loadingText="Signing you in…">
      Login
    </Button>,
  );
  expect(screen.getByRole("button", { name: "Signing you in…" })).toBeDisabled();
});

test("ButtonLink is a link, not a button", () => {
  render(<ButtonLink href="/pricing">See pricing</ButtonLink>);
  const link = screen.getByRole("link", { name: "See pricing" });
  expect(link).toHaveAttribute("href", "/pricing");
  expect(link).not.toHaveAttribute("target");
  expect(screen.queryByRole("button")).not.toBeInTheDocument();
});

test("ButtonLink opens other websites safely in a new tab", () => {
  render(<ButtonLink href="https://wa.me/">Chat on WhatsApp</ButtonLink>);
  const link = screen.getByRole("link", { name: "Chat on WhatsApp" });
  expect(link).toHaveAttribute("target", "_blank");
  expect(link).toHaveAttribute("rel", "noopener noreferrer");
});
