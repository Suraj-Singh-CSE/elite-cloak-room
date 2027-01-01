import { expect, test } from "vitest";
import { emptyDetails, normaliseMobile, validateDetails } from "./validate";

test.each([
  ["9876543210", "9876543210"],
  ["98765 43210", "9876543210"],
  ["98765-43210", "9876543210"],
  ["+91 98765 43210", "9876543210"],
  ["919876543210", "9876543210"],
  ["09876543210", "9876543210"],
  ["5876543210", undefined],
  ["98765 4321", undefined],
  ["(98765) 43210", undefined],
  ["98765a43210", undefined],
])("the mobile number %j is %j", (input, expected) => {
  expect(normaliseMobile(input)).toBe(expected);
});

test("name and mobile number are needed, the email address is optional", () => {
  expect(validateDetails(emptyDetails)).toEqual({
    ok: false,
    errors: { fullName: "Enter your full name.", mobile: "Enter your mobile number." },
  });
  expect(
    validateDetails({ fullName: "  Rahul Sharma ", mobile: "98765 43210", email: " " }),
  ).toEqual({ ok: true, details: { fullName: "Rahul Sharma", phone: "9876543210" } });
});

test("a name needs letters and at most 100 characters", () => {
  const check = (fullName: string) =>
    validateDetails({ fullName, mobile: "9876543210", email: "" });
  expect(check("12345")).toMatchObject({ errors: { fullName: "Enter your name with letters." } });
  expect(check("Rahul\nSharma")).toMatchObject({
    errors: { fullName: "Enter your name with letters." },
  });
  expect(check("a".repeat(101))).toMatchObject({
    errors: { fullName: "Use at most 100 characters for your name." },
  });
  expect(check("राहुल शर्मा")).toMatchObject({ ok: true });
});

test("an email address needs a dot after the @", () => {
  const check = (email: string) =>
    validateDetails({ fullName: "Rahul", mobile: "9876543210", email });
  expect(check("rahul@example")).toMatchObject({
    errors: { email: "Enter a valid email address." },
  });
  expect(check(" rahul@example.com ")).toMatchObject({
    details: { email: "rahul@example.com" },
  });
});
