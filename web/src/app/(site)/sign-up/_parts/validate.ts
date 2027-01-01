import { signUpText } from "@/content/sign-up";

/*
 * The checks of step 1 in the browser, the same as SignUpInput and PhoneNumber in the backend, so
 * that most mistakes are shown before anything is sent. The API checks everything again.
 */

const { errors } = signUpText;

export type DetailsField = "fullName" | "mobile" | "email";
export type DetailsValues = Record<DetailsField, string>;
export type DetailsErrors = Partial<Record<DetailsField, string>>;

export type CheckedDetails = {
  fullName: string;
  /** 10 digits, starting with 6, 7, 8 or 9. */
  phone: string;
  /** Undefined when left empty: it is optional. */
  email?: string;
};

export const emptyDetails: DetailsValues = { fullName: "", mobile: "", email: "" };

const maxName = 100;
const maxEmail = 254;
const emailPattern = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
// Control characters and line or paragraph separators, which a name or an address never needs.
const control = /[\p{Cc}\u2028\u2029]/u;
const letter = /\p{L}/u;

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

export function validateDetails(
  values: DetailsValues,
): { ok: true; details: CheckedDetails } | { ok: false; errors: DetailsErrors } {
  const found: DetailsErrors = {};

  const fullName = values.fullName.trim();
  if (!fullName) found.fullName = errors.fullNameMissing;
  else if (Array.from(fullName).length > maxName) found.fullName = errors.fullNameTooLong;
  else if (control.test(fullName) || !letter.test(fullName))
    found.fullName = errors.fullNameLetters;

  const phone = normaliseMobile(values.mobile);
  if (!values.mobile.trim()) found.mobile = errors.mobileMissing;
  else if (!phone) found.mobile = errors.mobileInvalid;

  const email = values.email.trim();
  if (email && (email.length > maxEmail || control.test(email) || !emailPattern.test(email))) {
    found.email = errors.emailInvalid;
  }

  if (Object.keys(found).length > 0 || !phone) return { ok: false, errors: found };
  return { ok: true, details: { fullName, phone, email: email || undefined } };
}
