import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, test } from "vitest";
import { FaqAccordion, type FaqItem } from "./faq-accordion";

const items: FaqItem[] = [
  { id: "included", question: "What's included?", answer: "Storage, pick-up and drop-off." },
  { id: "longer", question: "Can I store longer?", answer: "Yes, week by week." },
  { id: "pay", question: "When do I pay?", answer: "When you book." },
];

function question(name: string) {
  return screen.getByRole("button", { name });
}

test("each question is a button in a heading, connected to its answer", () => {
  render(<FaqAccordion items={items} defaultOpen={["included"]} />);
  const button = question("What's included?");
  expect(screen.getByRole("heading", { level: 3, name: "What's included?" })).toContainElement(
    button,
  );
  expect(button).toHaveAttribute("aria-expanded", "true");
  const answer = document.getElementById(button.getAttribute("aria-controls") ?? "");
  expect(answer).toHaveTextContent("Storage, pick-up and drop-off.");
  expect(screen.getByRole("region", { name: "What's included?" })).toBe(answer);
});

test("answers are closed unless asked for", () => {
  render(<FaqAccordion items={items} />);
  for (const { question: name } of items) {
    expect(question(name)).toHaveAttribute("aria-expanded", "false");
  }
  expect(screen.queryByText("When you book.")).not.toBeVisible();
});

test("opening one question closes the other by default", async () => {
  render(<FaqAccordion items={items} defaultOpen={["included"]} />);
  await userEvent.click(question("When do I pay?"));
  expect(question("When do I pay?")).toHaveAttribute("aria-expanded", "true");
  expect(screen.getByText("When you book.")).toBeVisible();
  expect(question("What's included?")).toHaveAttribute("aria-expanded", "false");
  expect(screen.queryByText("Storage, pick-up and drop-off.")).not.toBeVisible();

  await userEvent.click(question("When do I pay?"));
  expect(question("When do I pay?")).toHaveAttribute("aria-expanded", "false");
});

test("several can be open with allowMultiple", async () => {
  render(<FaqAccordion items={items} allowMultiple defaultOpen={["included", "longer"]} />);
  await userEvent.click(question("When do I pay?"));
  for (const { question: name } of items) {
    expect(question(name)).toHaveAttribute("aria-expanded", "true");
  }
});

test("only the first default stays open without allowMultiple", () => {
  render(<FaqAccordion items={items} defaultOpen={["included", "longer"]} />);
  expect(question("What's included?")).toHaveAttribute("aria-expanded", "true");
  expect(question("Can I store longer?")).toHaveAttribute("aria-expanded", "false");
});

test("works with the keyboard", async () => {
  render(<FaqAccordion items={items} />);
  await userEvent.tab();
  expect(question("What's included?")).toHaveFocus();

  await userEvent.keyboard("{Enter}");
  expect(question("What's included?")).toHaveAttribute("aria-expanded", "true");
  await userEvent.keyboard(" ");
  expect(question("What's included?")).toHaveAttribute("aria-expanded", "false");

  await userEvent.keyboard("{ArrowDown}");
  expect(question("Can I store longer?")).toHaveFocus();
  await userEvent.keyboard("{End}");
  expect(question("When do I pay?")).toHaveFocus();
  await userEvent.keyboard("{ArrowDown}");
  expect(question("What's included?")).toHaveFocus();
  await userEvent.keyboard("{ArrowUp}");
  expect(question("When do I pay?")).toHaveFocus();
  await userEvent.keyboard("{Home}");
  expect(question("What's included?")).toHaveFocus();
});

test("the heading level can be changed", () => {
  render(<FaqAccordion items={items} headingLevel="h4" />);
  expect(screen.getAllByRole("heading", { level: 4 })).toHaveLength(3);
});

test("two lists on one page do not share ids", () => {
  render(
    <>
      <FaqAccordion items={items} />
      <FaqAccordion items={items} />
    </>,
  );
  const ids = screen.getAllByRole("button").map((button) => button.getAttribute("aria-controls"));
  expect(new Set(ids).size).toBe(ids.length);
});
