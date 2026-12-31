import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { StepList, type Step } from "./step-list";

const steps: Step[] = [
  { id: "book", title: "Book online", description: "Choose a plan.", points: ["Pick a date"] },
  { id: "pick-up", title: "We pick up", description: "We come to your hostel." },
  { id: "store", title: "Store safely", description: "Kept in our warehouse." },
];

test("steps are an ordered list, numbered in order", () => {
  const { container } = render(<StepList steps={steps} />);
  expect(container.querySelectorAll("ol > li")).toHaveLength(3);
  expect(
    screen.getAllByRole("heading", { level: 3 }).map((heading) => heading.textContent),
  ).toEqual(["1Step 1: Book online", "2Step 2: We pick up", "3Step 3: Store safely"]);
});

test("screen readers hear the step number once, in words", () => {
  render(<StepList steps={steps} />);
  expect(screen.getByRole("heading", { name: "Step 2: We pick up" })).toBeInTheDocument();
});

test("ticked points are shown when given", () => {
  render(<StepList steps={steps} />);
  expect(screen.getByText("Pick a date").closest("ul")).toBeInTheDocument();
});

test("the illustration alternates sides, starting where asked", () => {
  const withMedia = steps.map((step) => ({ ...step, media: <span>{step.id} picture</span> }));
  const { container } = render(<StepList steps={withMedia} firstMedia="start" />);
  const rows = Array.from(container.querySelectorAll("ol > li > div"));
  expect(rows.map((row) => row.classList.contains("md:flex-row-reverse"))).toEqual([
    true,
    false,
    true,
  ]);
});

test("the illustration panel is lavender unless the page background is asked for", () => {
  const withMedia: Step[] = steps.map((step, index) => ({
    ...step,
    media: <span>{step.id} picture</span>,
    mediaBackground: index === 1 ? "page" : undefined,
  }));
  render(<StepList steps={withMedia} />);
  const panel = (id: string) => screen.getByText(`${id} picture`).parentElement;
  expect(panel("book")).toHaveClass("bg-lavender-soft");
  expect(panel("pick-up")).toHaveClass("bg-page");
});
