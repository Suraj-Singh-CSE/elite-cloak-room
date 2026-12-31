import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, test } from "vitest";
import type { FaqTopic } from "@/content/how-it-works";
import { FaqTopics } from "./faq-topics";

const topics: FaqTopic[] = [
  {
    id: "booking",
    label: "Booking",
    items: [
      { id: "how", question: "How do I book?", answer: "Online." },
      { id: "early", question: "How early?", answer: "Two days." },
    ],
  },
  {
    id: "payment",
    label: "Payment",
    items: [{ id: "when", question: "When do I pay?", answer: "When you book." }],
  },
  {
    id: "drop-off",
    label: "Drop-off",
    items: [{ id: "otp", question: "What is the OTP for?", answer: "Handover." }],
  },
];

test("shows the first topic with its first question open", () => {
  render(<FaqTopics topics={topics} label="Question topics" />);
  expect(screen.getByRole("tablist", { name: "Question topics" })).toBeInTheDocument();
  expect(screen.getByRole("tab", { name: "Booking" })).toHaveAttribute("aria-selected", "true");
  expect(screen.getByRole("tabpanel", { name: "Booking" })).toBeInTheDocument();
  expect(screen.getByRole("button", { name: "How do I book?" })).toHaveAttribute(
    "aria-expanded",
    "true",
  );
  expect(screen.queryByText("When do I pay?")).not.toBeInTheDocument();
});

test("a click shows another topic", async () => {
  render(<FaqTopics topics={topics} label="Question topics" />);
  await userEvent.click(screen.getByRole("tab", { name: "Payment" }));
  expect(screen.getByRole("tab", { name: "Payment" })).toHaveAttribute("aria-selected", "true");
  expect(screen.getByText("When you book.")).toBeVisible();
});

test("works with the keyboard", async () => {
  render(<FaqTopics topics={topics} label="Question topics" />);
  await userEvent.tab();
  expect(screen.getByRole("tab", { name: "Booking" })).toHaveFocus();
  await userEvent.keyboard("{ArrowRight}");
  expect(screen.getByRole("tab", { name: "Payment" })).toHaveFocus();
  expect(screen.getByRole("tab", { name: "Payment" })).toHaveAttribute("aria-selected", "true");
  await userEvent.keyboard("{ArrowLeft}{ArrowLeft}");
  expect(screen.getByRole("tab", { name: "Drop-off" })).toHaveFocus();
  await userEvent.keyboard("{Home}");
  expect(screen.getByRole("tab", { name: "Booking" })).toHaveFocus();
  await userEvent.keyboard("{End}");
  expect(screen.getByRole("tab", { name: "Drop-off" })).toHaveFocus();
});
