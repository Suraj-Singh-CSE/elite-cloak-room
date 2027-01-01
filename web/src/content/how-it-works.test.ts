import { readFileSync } from "node:fs";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { expect, test } from "vitest";
import { faqTopics, howItWorksCta, steps } from "./how-it-works";

test("no price is typed in the page text", () => {
  // Prices come from packages/config, so a "₹" followed by a digit means one was typed.
  expect(readFileSync("src/content/how-it-works.ts", "utf8")).not.toMatch(/₹\s*\d/);
});

test("the steps use the rules of the settings file", () => {
  const store = steps.find((step) => step.id === "store")!;
  expect(store.description).toContain(`${settings.storage.includedDays} days`);
  expect(store.points).toContain(
    `Extend anytime for ${formatRupees(settings.storage.extraWeekPaise)} per week`,
  );
  expect(howItWorksCta.text).toContain(formatRupees(settings.plans.basic.pricePaise));
});

test("plans that are switched off are marked as coming soon", () => {
  const choose = steps[0]!.points[0]!;
  const allOn = settings.features.groupBooking && settings.features.customPlan;
  expect(choose.includes("coming soon")).toBe(!allOn);
});

test("every topic has questions with unique ids", () => {
  const ids = faqTopics.flatMap((topic) => topic.items.map((item) => item.id));
  expect(faqTopics.every((topic) => topic.items.length > 0)).toBe(true);
  expect(new Set(ids).size).toBe(ids.length);
});
