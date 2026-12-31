import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import HomePage from "./page";

it("has one h1 and a heading for every section", () => {
  render(<HomePage />);
  expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  for (const name of [
    "Services We Offer",
    "Operation Mode",
    "Student-friendly Plans",
    "Our Presence",
    "Ready to go home light?",
  ]) {
    expect(screen.getByRole("heading", { level: 2, name })).toBeInTheDocument();
  }
});

it("has no form, because signing up for a new city has no API yet", () => {
  const { container } = render(<HomePage />);
  expect(container.querySelector("form, input")).toBeNull();
  // No contact detail is confirmed in the settings yet, so it goes to the Support page and says so.
  expect(
    screen.getByRole("link", { name: "Notify me — opens our support page" }),
  ).toHaveAttribute("href", "/support");
  expect(
    screen.getByText("Message us your city and we'll tell you when we launch there."),
  ).toBeInTheDocument();
});
