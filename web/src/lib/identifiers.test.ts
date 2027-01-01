import { expect, test } from "vitest";
import { isEmailAddress, maskMobile, normaliseMobile } from "./identifiers";

test.each([
  ["98765 43210", "9876543210"],
  ["+91 98765-43210", "9876543210"],
  ["09876543210", "9876543210"],
  ["919876543210", "9876543210"],
  ["12345", undefined],
  ["5876543210", undefined],
  ["rahul@example.com", undefined],
])("normaliseMobile(%j) is %j", (value, expected) => {
  expect(normaliseMobile(value)).toBe(expected);
});

test.each([
  ["rahul@example.com", true],
  [" rahul@example.co.in ", true],
  ["rahul@", false],
  ["rahul@example", false],
  ["a@b@c.in", false],
  ["ra hul@example.com", false],
  [`${"a".repeat(250)}@b.in`, false],
])("isEmailAddress(%j) is %j", (value, expected) => {
  expect(isEmailAddress(value)).toBe(expected);
});

test("maskMobile masks like the API", () => {
  expect(maskMobile("9876543210")).toBe("+91********10");
});
