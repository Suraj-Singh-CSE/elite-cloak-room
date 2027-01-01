import { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, test } from "vitest";
import { OtpInput } from "./otp-input";

function Code({ error }: { error?: string }) {
  const [value, setValue] = useState("");
  return <OtpInput label="6-digit code" value={value} onChange={setValue} error={error} />;
}

test("one labelled field for screen readers; the boxes are decoration", () => {
  const { container } = render(<Code />);
  const input = screen.getByRole("textbox", { name: "6-digit code" });
  expect(input).toHaveAttribute("autocomplete", "one-time-code");
  expect(input).toHaveAttribute("inputmode", "numeric");
  expect(input).toHaveAttribute("pattern", "[0-9]{6}");
  expect(container.querySelector('[aria-hidden="true"]')?.children).toHaveLength(6);
});

test("keeps digits only, at most six, and Backspace removes the last", async () => {
  const user = userEvent.setup();
  render(<Code />);
  const input = screen.getByRole("textbox", { name: "6-digit code" });
  await user.type(input, "4a8-2 7199");
  expect(input).toHaveValue("482719");
  await user.keyboard("{Backspace}{Backspace}");
  expect(input).toHaveValue("4827");
  await user.clear(input);
  await user.paste("48 27 19");
  expect(input).toHaveValue("482719");
});

test("shows each digit in its box", async () => {
  const user = userEvent.setup();
  const { container } = render(<Code />);
  await user.type(screen.getByRole("textbox"), "48");
  const boxes = container.querySelector('[aria-hidden="true"]')!.children;
  expect(boxes[0]).toHaveTextContent("4");
  expect(boxes[1]).toHaveTextContent("8");
  expect(boxes[2]).toHaveTextContent("");
});

test("an error is announced with the field", () => {
  render(<Code error="That code didn't work." />);
  const input = screen.getByRole("textbox", { name: "6-digit code" });
  expect(input).toHaveAttribute("aria-invalid", "true");
  expect(input).toHaveAccessibleDescription("That code didn't work.");
});
