/*
 * The rules of a new password, the same as PasswordPolicy in the backend
 * (backend/src/main/java/com/elitecloakroom/api/security/PasswordPolicy.java): at least 8 and at most
 * 128 characters, a number, a symbol, and not the mobile number. The screens use them for the live
 * checklist only; the API checks the password again and has the last word.
 */

export const passwordMinLength = 8;
export const passwordMaxLength = 128;

export type PasswordCheck = {
  /** At least 8 characters (and at most 128). */
  length: boolean;
  /** At least one number and at least one symbol. */
  numberAndSymbol: boolean;
  /** Not the mobile number, with or without +91. */
  notPhone: boolean;
};

/** Letters, numbers (any script), accents and spaces are not symbols; everything else is. */
const symbol = /[^\p{L}\p{Nd}\p{M}\p{Z}\s]/u;
const digit = /\p{Nd}/u;
const letter = /\p{L}/u;

/** The backend counts Unicode code points after NFKC normalization. */
function normalized(password: string): string {
  return password.normalize("NFKC");
}

function asciiDigits(text: string): string {
  return text.replace(/[^0-9]/g, "");
}

/**
 * True when the password is the phone number once everything but the numbers is removed
 * ("+91 98765-43210!" counts), as long as it has no letters. `phone` is the 10-digit number.
 */
export function isPhoneNumber(password: string, phone: string | undefined): boolean {
  if (!phone) return false;
  const text = normalized(password);
  const passwordDigits = asciiDigits(text);
  if (passwordDigits.length === 0 || letter.test(text)) return false;
  const phoneDigits = asciiDigits(phone);
  const national = phoneDigits.length > 10 ? phoneDigits.slice(-10) : phoneDigits;
  return passwordDigits === national || passwordDigits === `91${national}`;
}

/** Which lines of the checklist a password meets. */
export function checkPassword(password: string, phone?: string): PasswordCheck {
  const text = normalized(password);
  const length = Array.from(text).length;
  return {
    length: length >= passwordMinLength && length <= passwordMaxLength,
    numberAndSymbol: digit.test(text) && symbol.test(text),
    notPhone: password.length > 0 && !isPhoneNumber(password, phone),
  };
}

/** True when every rule is met. */
export function passwordMeetsRules(password: string, phone?: string): boolean {
  const check = checkPassword(password, phone);
  return check.length && check.numberAndSymbol && check.notPhone;
}
