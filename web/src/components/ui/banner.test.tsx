import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { Banner } from "./banner";

test("an error banner is an alert; others are a polite status", () => {
  render(
    <>
      <Banner>Too many attempts.</Banner>
      <Banner tone="info">We&apos;ve sent you a new code.</Banner>
    </>,
  );
  expect(screen.getByRole("alert")).toHaveTextContent("Too many attempts.");
  expect(screen.getByRole("status")).toHaveTextContent("We've sent you a new code.");
});
