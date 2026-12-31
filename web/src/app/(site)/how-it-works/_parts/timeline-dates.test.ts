import { expect, test } from "vitest";
import { timelineDates } from "./timeline-dates";

test("gives the dates of the design's example", () => {
  expect(
    timelineDates({ bookedOn: { month: 5, day: 10 }, daysToPickUp: 5, includedDays: 60 }),
  ).toEqual({ bookedOn: "10 May", pickUp: "15 May", storedUntil: "14 Jul" });
});

test("follows the days of storage included", () => {
  expect(
    timelineDates({ bookedOn: { month: 5, day: 10 }, daysToPickUp: 5, includedDays: 30 })
      .storedUntil,
  ).toBe("14 Jun");
});

test("crosses the end of the year", () => {
  expect(
    timelineDates({ bookedOn: { month: 12, day: 20 }, daysToPickUp: 2, includedDays: 14 }),
  ).toEqual({ bookedOn: "20 Dec", pickUp: "22 Dec", storedUntil: "5 Jan" });
});
