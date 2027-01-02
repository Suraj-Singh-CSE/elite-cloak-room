import { expect, test } from "vitest";
import { priced } from "@/test/booking-fixtures";
import { calendarFile } from "./calendar";

test("the pick-up as an iCalendar event in UTC (11 AM – 1 PM in India is 05:30–07:30 UTC)", () => {
  const { name, contents } = calendarFile(priced(), {
    title: "Elite Cloak Room pick-up (ECR-7K3M9QXD)",
    location: "BH-4, Room 512, LPU Campus",
    now: new Date("2027-01-01T10:00:00Z"),
  });
  expect(name).toBe("elite-cloak-room-ECR-7K3M9QXD.ics");
  const lines = contents.split("\r\n");
  expect(lines[0]).toBe("BEGIN:VCALENDAR");
  expect(lines).toContain("DTSTART:20270515T053000Z");
  expect(lines).toContain("DTEND:20270515T073000Z");
  expect(lines).toContain("DTSTAMP:20270101T100000Z");
  expect(lines).toContain("SUMMARY:Elite Cloak Room pick-up (ECR-7K3M9QXD)");
  // Commas and semicolons are escaped, as RFC 5545 asks.
  expect(lines).toContain("LOCATION:BH-4\\, Room 512\\, LPU Campus");
  expect(contents.endsWith("END:VCALENDAR\r\n")).toBe(true);
});
