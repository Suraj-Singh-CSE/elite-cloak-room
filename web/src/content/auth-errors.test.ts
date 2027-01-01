import { expect, test } from "vitest";
import { ApiError } from "@/lib/api/api-error";
import { formatWait, messageForError, passwordProblemLines } from "./auth-errors";

test.each([
  [1, "1 second"],
  [30, "30 seconds"],
  [60, "1 minute"],
  [61, "2 minutes"],
  [600, "10 minutes"],
  [3600, "1 hour"],
  [7200, "2 hours"],
])("a wait of %i s reads %s", (seconds, text) => {
  expect(formatWait(seconds)).toBe(text);
});

test("the message is chosen by reason, with the wait of a 429", () => {
  expect(
    messageForError(new ApiError({ status: 401, reason: "wrong-credentials", detail: "x" })),
  ).toBe("Incorrect mobile number, email or password. Try again or reset it.");
  expect(
    messageForError(
      new ApiError({ status: 429, reason: "too-many-attempts", detail: "x", retryAfter: 600 }),
    ),
  ).toBe("Too many attempts. For your security, please try again in 10 minutes.");
  expect(
    messageForError(
      new ApiError({ status: 429, reason: "resend-cooldown", detail: "x", retryAfter: 20 }),
    ),
  ).toBe("We just sent you a code. You can ask for a new one in 20 seconds.");
});

test("without a reason, the status decides; the API's detail is never shown", () => {
  expect(messageForError(new ApiError({ status: 0, detail: "x" }))).toMatch(/reach our server/);
  expect(messageForError(new ApiError({ status: 503, detail: "secret detail" }))).not.toContain(
    "secret",
  );
  expect(messageForError(new Error("boom"))).toBe("Something went wrong. Please try again.");
});

test("password problems become the D17 lines", () => {
  const error = new ApiError({
    status: 422,
    reason: "password-rules",
    detail: "x",
    passwordProblems: [
      { reason: "too-short", rule: "LENGTH", message: "must have at least 8 characters" },
      { reason: "same-as-phone", rule: "NOT_PHONE", message: "must not be your phone number" },
    ],
  });
  expect(passwordProblemLines(error)).toEqual([
    "Use at least 8 characters.",
    "Don't use your mobile number as your password.",
  ]);
});
