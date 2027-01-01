import { expect, test } from "vitest";
import {
  addDays,
  addMonths,
  daysBetween,
  formatDayMonthYear,
  formatLongDate,
  formatMonth,
  formatWeekdayDayMonth,
  lastIncludedDay,
  monthRange,
  monthWeeks,
  todayInIndia,
} from "./dates";

test("dates are counted in whole Indian days, across months and years", () => {
  expect(addDays("2027-05-31", 1)).toBe("2027-06-01");
  expect(addDays("2027-01-01", -1)).toBe("2026-12-31");
  expect(daysBetween("2027-05-10", "2027-05-24")).toBe(14);
  expect(addMonths("2027-12", 1)).toBe("2028-01");
  expect(addMonths("2027-01", -1)).toBe("2026-12");
});

test("one availability call per month: its first and last day", () => {
  expect(monthRange("2027-02")).toEqual({ from: "2027-02-01", to: "2027-02-28" });
  expect(monthRange("2028-02")).toEqual({ from: "2028-02-01", to: "2028-02-29" });
  expect(monthRange("2027-05")).toEqual({ from: "2027-05-01", to: "2027-05-31" });
});

test("the weeks of a month start on Monday, as in C3", () => {
  const weeks = monthWeeks("2027-05");
  // 1 May 2027 is a Saturday.
  expect(weeks[0]).toEqual([null, null, null, null, null, "2027-05-01", "2027-05-02"]);
  expect(weeks.at(-1)).toEqual(["2027-05-31", null, null, null, null, null, null]);
  expect(weeks).toHaveLength(6);
});

test("the pick-up date is day 1 of the included days, as the backend counts", () => {
  expect(lastIncludedDay("2027-05-15", 60)).toBe("2027-07-13");
});

test("today is the date in India, whatever the browser's time zone", () => {
  // 20:00 UTC on 31 Dec is already 1 Jan in India (UTC+5:30).
  expect(todayInIndia(new Date("2026-12-31T20:00:00Z"))).toBe("2027-01-01");
  expect(todayInIndia(new Date("2026-12-31T18:00:00Z"))).toBe("2026-12-31");
});

test("the calendar's words", () => {
  expect(formatMonth("2027-05")).toBe("May 2027");
  expect(formatLongDate("2027-05-15")).toBe("Saturday, 15 May 2027");
  expect(formatWeekdayDayMonth("2027-05-15")).toBe("Saturday, 15 May");
  expect(formatDayMonthYear("2027-07-13")).toBe("13 Jul 2027");
});
