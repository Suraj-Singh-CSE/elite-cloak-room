import { expect, test } from "vitest";
import { formatShortAddress, formatSlot, formatVisitShort } from "./format";
import { pickupVisit } from "@/test/visit-fixtures";

test("a slot drops the first AM or PM when both ends share it, as in C3", () => {
  expect(formatSlot("09:00", "11:00")).toBe("9 – 11 AM");
  expect(formatSlot("11:00", "13:00")).toBe("11 AM – 1 PM");
  expect(formatSlot("14:00", "16:00")).toBe("2 – 4 PM");
  expect(formatSlot("09:30", "11:00")).toBe("9:30 – 11 AM");
});

test("the short address and visit of the summary card", () => {
  expect(formatShortAddress(pickupVisit().address)).toBe("BH-4, Room 512");
  expect(
    formatShortAddress({ kind: "HOME", hostel: null, room: null, house: "12 MG Road", street: "Sector 5" }),
  ).toBe("12 MG Road, Sector 5");
  expect(formatVisitShort(pickupVisit())).toBe("BH-4, Room 512 · Sat 15 May · 11 AM – 1 PM");
});
