import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, test } from "vitest";
import { Input } from "./input";
import { PasswordInput } from "./password-input";
import { Textarea } from "./textarea";

test("the label and hint belong to the field", () => {
  render(<Input label="Email" hint="We send your receipt here." />);
  const input = screen.getByLabelText("Email");
  expect(input).toHaveAccessibleDescription("We send your receipt here.");
  expect(input).not.toHaveAttribute("aria-invalid");
});

test("an error marks the field as invalid and replaces the hint", () => {
  render(<Input label="Mobile number" prefix="+91" hint="10 digits" error="Enter a valid number." />);
  const input = screen.getByLabelText("Mobile number");
  expect(input).toBeInvalid();
  expect(input).toHaveAccessibleDescription("+91 Enter a valid number.");
});

test("two fields with the same label stay separate", () => {
  render(
    <>
      <Input label="Room" />
      <Textarea label="Room" />
    </>,
  );
  const [first, second] = screen.getAllByLabelText("Room");
  expect(first?.id).not.toBe(second?.id);
});

test("the eye button shows and hides the password", async () => {
  render(<PasswordInput label="Password" autoComplete="current-password" />);
  const input = screen.getByLabelText("Password");
  const toggle = screen.getByRole("button", { name: "Show password" });
  await userEvent.type(input, "abc");
  expect(input).toHaveAttribute("type", "password");
  expect(toggle).toHaveAttribute("aria-pressed", "false");

  await userEvent.click(toggle);
  expect(input).toHaveAttribute("type", "text");
  expect(input).toHaveValue("abc");
  expect(toggle).toHaveAttribute("aria-pressed", "true");

  await userEvent.click(toggle);
  expect(input).toHaveAttribute("type", "password");
});
