import { signUpText } from "@/content/sign-up";
import { normaliseMobile } from "@/lib/identifiers";

export { normaliseMobile };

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
