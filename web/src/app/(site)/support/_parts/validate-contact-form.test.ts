import { describe, expect, test } from "vitest";
import {
  contactFormLimits,
  normaliseIndianMobile,
  validateContactForm,
  type ContactFormValues,
} from "./validate-contact-form";

const topics = ["pick-up", "other"];

const valid: ContactFormValues = {
  name: "  Asha   Verma ",
  phone: "+91 98765 43210",
  email: " asha@example.com ",
  topic: "pick-up",
  bookingId: "",
  message: "  When is my pick-up?  ",
};

function errorsFor(values: Partial<ContactFormValues>) {
  const result = validateContactForm({ ...valid, ...values }, topics);
  return result.ok ? {} : result.errors;
}

describe("Indian mobile numbers", () => {
  test.each([
    ["9876543210", "9876543210"],
    ["98765 43210", "9876543210"],
    ["+91 98765-43210", "9876543210"],
    ["+919876543210", "9876543210"],
    ["919876543210", "9876543210"],
    ["09876543210", "9876543210"],
    ["(987) 654 3210", "9876543210"],
  ])("%s is accepted", (input, expected) => {
    expect(normaliseIndianMobile(input)).toBe(expected);
  });

  test.each([
    "",
    "12345",
    "5876543210",
    "98765432100",
    "+1 9876543210",
    "98765abcde",
    "+91 0987654321",
  ])("%s is refused", (input) => {
    expect(normaliseIndianMobile(input)).toBeUndefined();
  });
});

test("a correct form gives the cleaned-up message", () => {
  expect(validateContactForm(valid, topics)).toEqual({
    ok: true,
    message: {
      name: "Asha Verma",
      phone: "9876543210",
      email: "asha@example.com",
      topic: "pick-up",
      message: "When is my pick-up?",
    },
  });
});

test("an empty form names every required field and not the optional booking ID", () => {
  const errors = errorsFor({ name: " ", phone: "", email: "", topic: "", message: "" });
  expect(Object.keys(errors).sort()).toEqual(["email", "message", "name", "phone", "topic"]);
});

test("the name must be 2 to 80 characters", () => {
  expect(errorsFor({ name: "A" }).name).toBeDefined();
  expect(errorsFor({ name: "A".repeat(contactFormLimits.nameMax + 1) }).name).toBeDefined();
  expect(errorsFor({ name: "Al" }).name).toBeUndefined();
});

test("the phone and email must be real-looking", () => {
  expect(errorsFor({ phone: "12345" }).phone).toMatch(/10-digit/);
  expect(errorsFor({ email: "asha@example" }).email).toBeDefined();
  expect(errorsFor({ email: "asha example.com" }).email).toBeDefined();
  expect(errorsFor({ email: `${"a".repeat(250)}@example.com` }).email).toBeDefined();
});

test("the topic must be one of the list", () => {
  expect(errorsFor({ topic: "refund-now" }).topic).toBe("Choose a topic.");
});

test("the booking ID is optional, kept in capitals and limited to letters, numbers and dashes", () => {
  const result = validateContactForm({ ...valid, bookingId: " ecr-10245 " }, topics);
  expect(result.ok && result.message.bookingId).toBe("ECR-10245");
  expect(errorsFor({ bookingId: "ECR 10245" }).bookingId).toBeDefined();
  expect(
    errorsFor({ bookingId: "E".repeat(contactFormLimits.bookingIdMax + 1) }).bookingId,
  ).toBeDefined();
});

test("the message must be 10 to 1000 characters", () => {
  expect(errorsFor({ message: "Too short" }).message).toBeDefined();
  expect(
    errorsFor({ message: "x".repeat(contactFormLimits.messageMax + 1) }).message,
  ).toBeDefined();
  expect(errorsFor({ message: "x".repeat(contactFormLimits.messageMax) }).message).toBeUndefined();
});
