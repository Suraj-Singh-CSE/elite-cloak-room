import { expect, test } from "vitest";
import { isConfirmed, settings, type SettingsPath } from "./index";

test("a listed value, and everything inside it, is not confirmed", () => {
  for (const { path } of settings.unconfirmed) {
    expect(isConfirmed(path as SettingsPath)).toBe(false);
    expect(isConfirmed(`${path}.inside` as SettingsPath)).toBe(false);
  }
});

test("a value that is not listed is confirmed", () => {
  expect(isConfirmed("business.name")).toBe(true);
});

test("the capacity of a time slot is a whole number the client still has to confirm", () => {
  expect(Number.isInteger(settings.visits.slotCapacity)).toBe(true);
  expect(settings.visits.slotCapacity).toBeGreaterThanOrEqual(1);
  expect(isConfirmed("visits.slotCapacity")).toBe(false);
});
