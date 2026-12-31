import { readFileSync } from "node:fs";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { expect, test } from "vitest";
import { addOns, compareTable, plans } from "./pricing";

test("no price is typed in the page text", () => {
  // Prices come from packages/config, so a "₹" followed by a digit means one was typed.
  expect(readFileSync("src/content/pricing.ts", "utf8")).not.toMatch(/₹\s*\d/);
});

test("the compare table still names the items of the Basic plan", () => {
  // The row label is written in the design's words. Update it when the Basic bundle changes.
  expect(settings.plans.basic.includes.map(({ item }) => item)).toEqual([
    "mattress",
    "pillow",
    "medium-box",
    "trolley-bag",
    "bucket",
  ]);
  expect(compareTable.rows[2]?.label).toBe("Mattress, pillows, box, bag, bucket");
});

test("the plans show the prices of the settings file", () => {
  expect(plans.map((plan) => plan.pricePaise)).toEqual([
    settings.plans.basic.pricePaise,
    settings.plans.group.pricePerPersonPaise,
    settings.itemPrices.standardPaise,
  ]);
  expect(addOns.find((addOn) => addOn.id === "extend")?.price).toBe(
    `${formatRupees(settings.storage.extraWeekPaise)} / week`,
  );
});

test("plans and add-ons that are switched off cannot be booked", () => {
  const [, group, custom] = plans;
  expect(Boolean(group?.action.href)).toBe(settings.features.groupBooking);
  expect(Boolean(custom?.action.href)).toBe(settings.features.customPlan);
  expect(addOns.find((addOn) => addOn.id === "packing")?.available).toBe(settings.features.packing);
  expect(addOns.find((addOn) => addOn.id === "same-day")?.available).toBe(
    settings.features.sameDay,
  );
});
