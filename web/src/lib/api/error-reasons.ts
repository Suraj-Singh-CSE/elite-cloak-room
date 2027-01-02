/*
 * Every `reason` an error of the API can carry. This mirrors the enum
 * backend/src/main/java/com/elitecloakroom/api/web/ErrorReason.java and the "Error reasons" table of
 * backend/README.md; error-reasons.test.ts fails when either has a reason that is missing here.
 * Screens choose their message by reason (see src/content/auth-errors.ts), never by `detail`.
 */
export const errorReasons = [
  "invalid",
  "invalid-phone",
  "identifier-invalid",
  "too-many-attempts",
  "resend-cooldown",
  "code-not-accepted",
  "verification-expired",
  "phone-not-available",
  "email-not-available",
  "wrong-credentials",
  "password-login-paused",
  "current-password-wrong",
  "no-password",
  "password-changed-meanwhile",
  "account-not-active",
  "login-ended",
  "password-rules",
  // Payments (part 3.4)
  "payments-unavailable",
  "payment-provider-unavailable",
  "booking-not-payable",
  "quote-expired",
  "payment-in-progress",
  "payment-not-verified",
  // Bookings and addresses (part 3.3)
  "booking-changed",
  "booking-not-editable",
  "booking-not-cancellable",
  "plan-not-available",
  "location-not-available",
  "too-many-drafts",
  "too-many-addresses",
  "address-not-found",
  "add-on-not-available",
  "packing-not-available",
  "pickup-required",
  "slot-full",
  "slot-past",
  "slot-outside-window",
  "slot-closed",
  "slot-too-soon",
] as const;

export type ErrorReason = (typeof errorReasons)[number];

/** The `reason` of each entry in `problems` of a `password-rules` error (PasswordPolicy.Problem). */
export const passwordProblemReasons = [
  "too-short",
  "too-long",
  "no-number",
  "no-symbol",
  "same-as-old",
  "same-as-phone",
] as const;

export type PasswordProblemReason = (typeof passwordProblemReasons)[number];

/** The line of the D17 checklist that a password problem belongs to. */
export type PasswordRule = "LENGTH" | "NUMBER_AND_SYMBOL" | "NOT_OLD" | "NOT_PHONE";

const reasonSet: ReadonlySet<string> = new Set(errorReasons);

export function isErrorReason(value: unknown): value is ErrorReason {
  return typeof value === "string" && reasonSet.has(value);
}
