import { expect, test } from "vitest";
import {
  formatDays,
  formatTime,
  supportHoursRows,
  supportHoursSummary,
  type SupportHours,
} from "./support-hours";

const hours: SupportHours[] = [
  {
    id: "weekdays",
    days: ["mon", "tue", "wed", "thu", "fri", "sat"],
    opens: "09:00",
    closes: "20:00",
  },
  { id: "sunday", days: ["sun"], opens: "10:00", closes: "18:00" },
];

test("times are written in the 12-hour clock", () => {
  expect(formatTime("09:00")).toBe("9 AM");
  expect(formatTime("20:00")).toBe("8 PM");
  expect(formatTime("09:30")).toBe("9:30 AM");
  expect(formatTime("12:00")).toBe("12 PM");
  expect(formatTime("00:15")).toBe("12:15 AM");
  expect(() => formatTime("9am")).toThrow();
});

test("days in a row become a range, one day is written in full, others are listed", () => {
  expect(formatDays(["mon", "tue", "wed", "thu", "fri", "sat"])).toBe("Mon – Sat");
  expect(formatDays(["sat", "mon", "tue", "wed", "thu", "fri"], { compact: true })).toBe("Mon–Sat");
  expect(formatDays(["sun"])).toBe("Sunday");
  expect(formatDays(["mon", "wed"])).toBe("Mon, Wed");
  expect(formatDays(["sat", "sun"])).toBe("Sat, Sun");
  expect(formatDays([])).toBe("");
});

test("the rows and the summary come from the settings", () => {
  expect(supportHoursRows(hours)).toEqual([
    { id: "weekdays", days: "Mon – Sat", times: "9 AM – 8 PM" },
    { id: "sunday", days: "Sunday", times: "10 AM – 6 PM" },
  ]);
  expect(supportHoursSummary(hours)).toBe("Mon–Sat · 9 AM – 8 PM");
  expect(supportHoursSummary([])).toBeUndefined();
});
