import { expect, test } from "vitest";
import { ApiError, apiErrorFromResponse, parseRetryAfter } from "./api-error";

const now = Date.parse("2027-01-01T10:00:00Z");

test.each([
  ["30", 30],
  [" 0 ", 0],
  ["900", 900],
  ["86400", 86400],
  ["86401", undefined],
  ["-5", undefined],
  ["1.5", undefined],
  ["soon", undefined],
  ["", undefined],
  [null, undefined],
  ["Fri, 01 Jan 2027 10:02:00 GMT", 120],
  ["Fri, 01 Jan 2027 09:00:00 GMT", 0],
  ["2027-01-01T10:02:00Z", undefined],
])("Retry-After %j is %j seconds", (header, seconds) => {
  expect(parseRetryAfter(header, now)).toBe(seconds);
});

test("a problem body becomes a typed ApiError", async () => {
  const response = new Response(
    JSON.stringify({
      status: 400,
      detail: "The request is not valid.",
      requestId: "abc",
      reason: "invalid",
      errors: [{ field: "email", message: "must be an email address" }, { field: 3 }],
    }),
    { status: 400, headers: { "Content-Type": "application/problem+json" } },
  );
  const error = await apiErrorFromResponse(response);
  expect(error).toBeInstanceOf(ApiError);
  expect(error).toMatchObject({
    status: 400,
    reason: "invalid",
    detail: "The request is not valid.",
    requestId: "abc",
    fieldErrors: [{ field: "email", message: "must be an email address" }],
  });
  expect(error.retryAfter).toBeUndefined();
});

test("password problems, and retryAfter from the body when the header is missing", async () => {
  const error = await apiErrorFromResponse(
    new Response(
      JSON.stringify({
        status: 422,
        reason: "password-rules",
        problems: [
          { reason: "no-symbol", rule: "NUMBER_AND_SYMBOL", message: "must contain a symbol" },
        ],
        retryAfter: 60,
      }),
      { status: 422, headers: { "Content-Type": "application/problem+json" } },
    ),
  );
  expect(error.passwordProblems).toEqual([
    { reason: "no-symbol", rule: "NUMBER_AND_SYMBOL", message: "must contain a symbol" },
  ]);
  expect(error.retryAfter).toBe(60);
});

test("an unknown reason is dropped and a body that is not JSON still gives an error", async () => {
  const unknown = await apiErrorFromResponse(
    new Response(JSON.stringify({ reason: "brand-new-reason" }), {
      status: 409,
      headers: { "Content-Type": "application/problem+json" },
    }),
  );
  expect(unknown.reason).toBeUndefined();
  expect(unknown.status).toBe(409);

  const html = await apiErrorFromResponse(
    new Response("<h1>Bad gateway</h1>", { status: 502, headers: { "Content-Type": "text/html" } }),
  );
  expect(html).toMatchObject({ status: 502, detail: "The request could not be handled." });
});
