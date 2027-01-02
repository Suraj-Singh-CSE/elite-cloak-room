import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { steps } from "@/content/how-it-works";
import HowItWorksPage from "./page";

test("every step shows the design's illustration with its alt text", () => {
  render(<HowItWorksPage />);
  const sources = steps.map((step) => screen.getByRole("img", { name: step.illustration }));
  expect(sources.map((image) => image.getAttribute("src"))).toEqual([
    "/illustrations/step-book.webp",
    "/illustrations/step-pick-up.webp",
    "/illustrations/step-store.webp",
    "/illustrations/step-drop-off.webp",
  ]);
  for (const image of sources) {
    expect(image.tagName).toBe("IMG");
    expect(image).toHaveAttribute("loading", "lazy");
  }
  expect(screen.queryByText("Illustration")).toBeNull();
});
