import { isApiError, type ApiError } from "@/lib/api/api-error";
import type {
  ErrorReason,
  PasswordProblemReason,
} from "@/lib/api/error-reasons";

/*
 * What the login, sign-up, account and booking screens say when the API refuses. Chosen by `reason`
 * (backend/README.md, "Error reasons"), never by the API's `detail`. error-reasons.test.ts fails when
 * the backend has a reason without a message here.
 *
 * Messages never say whether an account exists: "wrong-credentials" and "code-not-accepted" cover
 * every case on purpose.
 */
export const reasonMessages: Record<ErrorReason, string> = {
  invalid: "Some details aren't right. Check the highlighted fields.",
  "invalid-phone": "Enter a valid 10-digit mobile number.",
  "identifier-invalid": "Enter a valid mobile number or email address.",
  "too-many-attempts":
    "Too many attempts. For your security, please try again later.",
  "resend-cooldown":
    "We just sent you a code. Wait a moment before asking for a new one.",
  "code-not-accepted": "That code didn't work. Check it or request a new one.",
  "verification-expired":
    "Your phone check has expired. Verify your number again.",
  "phone-not-available":
    "This number can't be used to sign up. Try logging in.",
  "email-not-available":
    "This email address is already in use. Use another one.",
  "wrong-credentials":
    "Incorrect mobile number, email or password. Try again or reset it.",
  "password-login-paused":
    "Too many wrong passwords. Log in with a code instead, or try your password again later.",
  "current-password-wrong": "Your current password is incorrect.",
  "no-password":
    "Your account has no password yet. Use “Forgot password” to set one.",
  "password-changed-meanwhile":
    "Your password was just changed. Please try again.",
  "account-not-active":
    "This account can't be used right now. Contact support for help.",
  "login-ended": "Your session has ended. Please log in again.",
  "password-rules": "Your new password doesn't meet the rules below.",
  "payments-unavailable":
    "Online payment isn't available right now. Please try again later.",
  "payment-provider-unavailable":
    "We couldn't start the payment. Try again in a minute.",
  "booking-not-payable": "This booking isn't waiting for payment any more.",
  "quote-expired":
    "Your price has expired. Review your booking to get the latest price.",
  "payment-in-progress":
    "A payment for this booking is already being processed. Please wait.",
  "payment-not-verified":
    "We couldn't verify this payment. Check your booking again in a minute.",
  // Bookings and addresses (part 3.3)
  "booking-changed":
    "This booking was changed in another tab. We've loaded the latest version.",
  "booking-not-editable": "This booking can't be changed any more.",
  "booking-not-cancellable":
    "This booking can't be cancelled here. Contact support for help.",
  "plan-not-available":
    "This plan isn't available yet. Choose the Basic plan.",
  "location-not-available": "We don't serve this place yet.",
  "too-many-drafts":
    "You have too many unfinished bookings. Finish or cancel one first.",
  "too-many-addresses":
    "You've saved the most addresses allowed. Remove one first.",
  "address-not-found":
    "That address isn't in your saved addresses. Choose another one.",
  "add-on-not-available": "One of the add-ons isn't available. Remove it.",
  "packing-not-available": "The packing service isn't available right now.",
  "pickup-required": "Choose your pick-up date, time slot and address first.",
  "slot-full":
    "Sorry, this time slot just got full. Please pick another slot — your other details are saved.",
  "slot-past": "This date or time slot has passed. Choose another one.",
  "slot-outside-window": "This date can't be booked. Choose another one.",
  "slot-closed": "We don't visit on this date. Choose another one.",
  "slot-too-soon": "This date or time slot is too soon. Choose a later one.",
};

/** One line per broken password rule, as in the D17 checklist. */
export const passwordProblemMessages: Record<PasswordProblemReason, string> = {
  "too-short": "Use at least 8 characters.",
  "too-long": "Use at most 128 characters.",
  "no-number": "Add at least one number.",
  "no-symbol": "Add at least one symbol, like ! or @.",
  "same-as-old": "Choose a password different from your current one.",
  "same-as-phone": "Don't use your mobile number as your password.",
};

/** When an error has no reason, by status. 0 means the API could not be reached. */
export const statusMessages = {
  network:
    "We couldn't reach our server. Check your internet connection and try again.",
  unauthorized: "Please log in to continue.",
  forbidden: "You're not allowed to do this.",
  tooManyRequests:
    "Too many attempts. For your security, please try again later.",
  unavailable: "This isn't available right now. Try again in a minute.",
  fallback: "Something went wrong. Please try again.",
} as const;

/** "30 seconds", "1 minute", "10 minutes", "2 hours": the wait of a 429, rounded up. */
export function formatWait(seconds: number): string {
  if (seconds < 60) {
    const s = Math.max(1, Math.ceil(seconds));
    return `${s} second${s === 1 ? "" : "s"}`;
  }
  if (seconds < 60 * 60) {
    const m = Math.ceil(seconds / 60);
    return `${m} minute${m === 1 ? "" : "s"}`;
  }
  const h = Math.ceil(seconds / 3600);
  return `${h} hour${h === 1 ? "" : "s"}`;
}

const waitReasons: ReadonlySet<ErrorReason> = new Set([
  "too-many-attempts",
  "resend-cooldown",
  "password-login-paused",
]);

function withWait(error: ApiError, message: string): string {
  if (error.retryAfter === undefined) return message;
  const wait = formatWait(error.retryAfter);
  switch (error.reason) {
    case "resend-cooldown":
      return `We just sent you a code. You can ask for a new one in ${wait}.`;
    case "password-login-paused":
      return `Too many wrong passwords. Log in with a code instead, or try your password again in ${wait}.`;
    default:
      return `Too many attempts. For your security, please try again in ${wait}.`;
  }
}

/** The message a screen shows for any error thrown by the API client. */
export function messageForError(error: unknown): string {
  if (!isApiError(error)) return statusMessages.fallback;
  if (error.reason) {
    const message = reasonMessages[error.reason];
    return waitReasons.has(error.reason) ? withWait(error, message) : message;
  }
  if (error.status === 0) return statusMessages.network;
  if (error.status === 401) return statusMessages.unauthorized;
  if (error.status === 403) return statusMessages.forbidden;
  if (error.status === 429)
    return withWait(error, statusMessages.tooManyRequests);
  if (error.status === 503) return statusMessages.unavailable;
  return statusMessages.fallback;
}

/** The lines for the broken rules of a `password-rules` error, in the API's order. */
export function passwordProblemLines(error: ApiError): string[] {
  return (error.passwordProblems ?? []).map((problem) =>
    problem.reason in passwordProblemMessages
      ? passwordProblemMessages[problem.reason as PasswordProblemReason]
      : statusMessages.fallback,
  );
}
