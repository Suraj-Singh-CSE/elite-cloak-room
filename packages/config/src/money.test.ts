import { expect, test } from "vitest";
import { formatRupees } from "./money";

test.each([
  [0, "₹0"],
  [55900, "₹559"],
  [149900, "₹1,499"],
  [149950, "₹1,499.50"],
  [149905, "₹1,499.05"],
  [12345600, "₹1,23,456"],
])("%i paise is %s", (paise, expected) => {
  expect(formatRupees(paise)).toBe(expected);
});

test("part of a paisa is refused", () => {
  expect(() => formatRupees(99.5)).toThrow(RangeError);
  expect(() => formatRupees(Number.NaN)).toThrow(RangeError);
});
