import { expect, test } from "vitest";
import { checkPassword, isPhoneNumber, passwordMeetsRules } from "./password-rules";

const phone = "9876543210";

test.each([
  ["", { length: false, numberAndSymbol: false, notPhone: false }],
  ["short1!", { length: false, numberAndSymbol: true, notPhone: true }],
  ["longenough", { length: true, numberAndSymbol: false, notPhone: true }],
  ["longenough1", { length: true, numberAndSymbol: false, notPhone: true }],
  ["longenough!", { length: true, numberAndSymbol: false, notPhone: true }],
  ["Safe-pass1", { length: true, numberAndSymbol: true, notPhone: true }],
  ["x".repeat(128) + "1!", { length: false, numberAndSymbol: true, notPhone: true }],
])("%j meets %j", (password, expected) => {
  expect(checkPassword(password, phone)).toEqual(expected);
});

test("a space is not a symbol, but punctuation and emoji are", () => {
  expect(checkPassword("pass word 12").numberAndSymbol).toBe(false);
  expect(checkPassword("password12.").numberAndSymbol).toBe(true);
  expect(checkPassword("password12🙂").numberAndSymbol).toBe(true);
});

test("numbers and letters of other scripts count as the backend counts them", () => {
  // Devanagari digits are numbers; an accent on a letter is not a symbol.
  expect(checkPassword("पासवर्ड१२३४!").numberAndSymbol).toBe(true);
  expect(checkPassword("cafe\u0301cafe\u03011").numberAndSymbol).toBe(false);
});

test("characters are counted after NFKC normalization, as code points", () => {
  // Seven emoji are seven characters, not fourteen UTF-16 units.
  expect(checkPassword("🙂🙂🙂🙂🙂🙂🙂").length).toBe(false);
  expect(checkPassword("🙂🙂🙂🙂🙂🙂🙂🙂").length).toBe(true);
});

test.each([
  ["9876543210", true],
  ["+91 98765-43210!", true],
  ["919876543210", true],
  ["98765.43210", true],
  ["9876543210a", false],
  ["1234567890!", false],
  ["!!!", false],
])("%j is the phone number: %s", (password, expected) => {
  expect(isPhoneNumber(password, phone)).toBe(expected);
});

test("without a phone number, nothing counts as the phone number", () => {
  expect(isPhoneNumber("9876543210", undefined)).toBe(false);
});

test("a password meets the rules only when every line is met", () => {
  expect(passwordMeetsRules("Safe-pass1", phone)).toBe(true);
  expect(passwordMeetsRules("+91 98765-43210!", phone)).toBe(false);
  expect(passwordMeetsRules("Safepass1", phone)).toBe(false);
});
