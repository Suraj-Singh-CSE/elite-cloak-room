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

it("shows the design's illustrations with alt texts; only the hero's is loaded at once", () => {
  render(<HomePage />);
  // The hero and the drop-off step show the same picture, so the name is there twice.
  const sameName = screen.getAllByRole("img", { name: "Student on a scooter delivering luggage" });
  expect(sameName).toHaveLength(2);
  const hero = sameName[0];
  expect(hero).toHaveAttribute("src", "/illustrations/landing-hero.webp");
  expect(hero).toHaveAttribute("width", "700");
  expect(hero).toHaveAttribute("height", "594");
  expect(hero).not.toHaveAttribute("loading", "lazy");
  expect(hero).toHaveAttribute("fetchpriority", "high");

  for (const [name, src] of [
    ["Student booking on a phone", "/illustrations/step-book.webp"],
    ["Luggage loaded onto a pick-up truck", "/illustrations/step-pick-up.webp"],
    ["Luggage stored on warehouse shelves", "/illustrations/step-store.webp"],
  ]) {
    const step = screen.getByRole("img", { name });
    expect(step).toHaveAttribute("src", src);
    expect(step).toHaveAttribute("loading", "lazy");
  }
  expect(sameName[1]).toHaveAttribute("src", "/illustrations/step-drop-off.webp");
  expect(screen.queryByText(/^Illustration/)).toBeNull();
});
