import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, test } from "vitest";
import { Checkbox } from "./checkbox";

test("can be ticked with the label and the keyboard", async () => {
  render(<Checkbox label="Remember me" />);
  const checkbox = screen.getByRole("checkbox", { name: "Remember me" });
  await userEvent.click(screen.getByText("Remember me"));
  expect(checkbox).toBeChecked();
  checkbox.focus();
  await userEvent.keyboard(" ");
  expect(checkbox).not.toBeChecked();
});

test("an error is connected to the checkbox", () => {
  render(<Checkbox label="I agree" error="Please accept the terms." />);
  const checkbox = screen.getByRole("checkbox");
  expect(checkbox).toBeInvalid();
  expect(checkbox).toHaveAccessibleDescription("Please accept the terms.");
});
