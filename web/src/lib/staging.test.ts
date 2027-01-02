import { expect, test } from "vitest";
import { isStaging, parseStagingFlag } from "./staging";

test("only an exact true makes a staging build", () => {
  expect(parseStagingFlag("true")).toBe(true);
  expect(parseStagingFlag(" true ")).toBe(true);
  expect(parseStagingFlag(undefined)).toBe(false);
  expect(parseStagingFlag("")).toBe(false);
  expect(parseStagingFlag("false")).toBe(false);
});

test("anything else stops the build", () => {
  for (const value of ["yes", "1", "TRUE", "True", "staging", "on"]) {
    expect(() => parseStagingFlag(value)).toThrow(/STAGING must be "true", "false" or empty/);
  }
});

test("the tests run without STAGING", () => {
  expect(isStaging).toBe(false);
});
