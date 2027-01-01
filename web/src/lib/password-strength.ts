import { checkPassword } from "./password-rules";

/*
 * The strength bar of D17: four segments. It only encourages a longer password; the rules of
 * password-rules.ts (and of the API) decide what is accepted.
 */

export type PasswordStrength = {
  /** Filled segments, 0 to 4. */
  score: 0 | 1 | 2 | 3 | 4;
  level: "weak" | "fair" | "strong" | "very-strong";
};

/** Length at which a password that meets every rule fills the fourth segment. */
export const veryStrongLength = 16;

/**
 * One segment for each rule met (at least 8 characters; a number; a symbol), and the fourth for a
 * password of 16 characters or more that meets them all. 0 or 1: weak, 2: fair, 3: strong, 4: very
 * strong.
 */
export function passwordStrength(password: string): PasswordStrength {
  if (!password) return { score: 0, level: "weak" };
  const text = password.normalize("NFKC");
  const { length } = checkPassword(password);
  const hasNumber = /\p{Nd}/u.test(text);
  const hasSymbol = /[^\p{L}\p{Nd}\p{M}\p{Z}\s]/u.test(text);
  const met = [length, hasNumber, hasSymbol].filter(Boolean).length;
  const score: PasswordStrength["score"] =
    met === 3 && Array.from(text).length >= veryStrongLength ? 4 : (met as 0 | 1 | 2 | 3);
  const level = score >= 4 ? "very-strong" : score === 3 ? "strong" : score === 2 ? "fair" : "weak";
  return { score, level };
}
