import { expect, test } from "vitest";
import { passwordStrength } from "./password-strength";

test.each([
  ["", 0, "weak"],
  ["abc", 0, "weak"],
  ["abcdefgh", 1, "weak"],
  ["abcdefg1", 2, "fair"],
  ["abcdef1!", 3, "strong"],
  ["a-long-passphrase-1", 4, "very-strong"],
  ["aaaaaaaaaaaaaaaaaaaa", 1, "weak"],
] as const)("%j has %i segments (%s)", (password, score, level) => {
  expect(passwordStrength(password)).toEqual({ score, level });
});
