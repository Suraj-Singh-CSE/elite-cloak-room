/*
 * Mobile numbers and email addresses as people type them, checked like PhoneNumber.parse and the
 * email check of the backend, so that most mistakes show before anything is sent. The API checks
 * everything again.
 */

const emailPattern = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

/** A plausible email address: one "@", no spaces, a dot after the "@", at most 254 characters. */
export function isEmailAddress(value: string): boolean {
  const text = value.trim();
  return text.length <= 254 && !/[\p{Cc}\u2028\u2029]/u.test(text) && emailPattern.test(text);
}

/**
 * "98765 43210", "98765-43210", "+91 98765 43210", "09876543210" give "9876543210"; anything else
 * gives undefined. Spaces and dashes are the separators PhoneNumber.parse accepts.
 */
export function normaliseMobile(value: string): string | undefined {
  const digits = value.trim().replace(/[ -]/g, "");
  let national = digits;
  if (digits.startsWith("+91")) national = digits.slice(3);
  else if (digits.length === 12 && digits.startsWith("91")) national = digits.slice(2);
  else if (digits.length === 11 && digits.startsWith("0")) national = digits.slice(1);
  return /^[6-9][0-9]{9}$/.test(national) ? national : undefined;
}

/** "+91********10", as the API masks numbers. */
export function maskMobile(national: string): string {
  return `+91********${national.slice(-2)}`;
}
