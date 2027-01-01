import { authorizedRequest, publicRequest, type AccessTokens } from "./client";

/*
 * One typed function per login, sign-up and account address of the API. Bodies and answers match
 * the tables in backend/README.md. Errors are thrown as ApiError (see api-error.ts).
 *
 * The calls that log someone in (password, OTP, finished sign-up) return the tokens; pass them to
 * `loginWithTokens` of `useAuth()`, which keeps the access token in memory and loads the user. They
 * send cookies so the browser stores the refresh cookie; the other public calls send none.
 */

export type { AccessTokens };

/** 202 of every "send a code" address. `codeSentTo` is masked ("+91********10"). */
export type CodeSent = {
  codeSentTo: string;
  /** Seconds before "Resend" may be used. */
  resendAfter: number;
  /** Seconds the code stays valid. */
  validFor: number;
};

/** A phone number verified with a code, for the next step. Valid for `validFor` seconds, once. */
export type VerifiedTicket = { ticket: string; validFor: number };

export type UserRole = "STUDENT" | "STAFF" | "ADMIN" | (string & {});

/** GET /api/v1/me. Never the full phone number. */
export type Me = {
  id: string;
  fullName: string;
  /** "+91********10" */
  phoneMasked: string;
  email: string | null;
  role: UserRole;
  /** False for an account that has only ever logged in with a code. */
  hasPassword: boolean;
  /** ISO 8601 */
  createdAt: string;
};

// ---- Sign-up (D-B1) ----

export type SignUpStartRequest = { fullName: string; phone: string; email?: string };

export type SignUpCompleteRequest = {
  ticket: string;
  phone: string;
  fullName: string;
  email?: string;
  password: string;
  /** Must be true. */
  acceptedTerms: boolean;
  whatsappUpdates?: boolean;
};

const post = { method: "POST" } as const;
const postWithCookie = { method: "POST", withCookie: true } as const;

/** Step 1: 202 whether or not the number has an account. */
export function signUpStart(body: SignUpStartRequest): Promise<CodeSent> {
  return publicRequest("/api/v1/auth/sign-up/start", { ...post, body });
}

export function signUpResend(body: { phone: string }): Promise<CodeSent> {
  return publicRequest("/api/v1/auth/sign-up/resend", { ...post, body });
}

/** Step 2: the ticket for step 3 (15 minutes). */
export function signUpVerify(body: { phone: string; code: string }): Promise<VerifiedTicket> {
  return publicRequest("/api/v1/auth/sign-up/verify", { ...post, body });
}

/** Step 3: makes the account and logs it in (201, refresh cookie and tokens). */
export function signUpComplete(body: SignUpCompleteRequest): Promise<AccessTokens> {
  return publicRequest("/api/v1/auth/sign-up/complete", { ...postWithCookie, body });
}

// ---- Login (D-B2) ----

/** `identifier` is a mobile number or an email address. */
export function loginWithPassword(body: {
  identifier: string;
  password: string;
}): Promise<AccessTokens> {
  return publicRequest("/api/v1/auth/login/password", { ...postWithCookie, body });
}

export function requestLoginOtp(body: { phone: string }): Promise<CodeSent> {
  return publicRequest("/api/v1/auth/login/otp/request", { ...post, body });
}

export function loginWithOtp(body: { phone: string; code: string }): Promise<AccessTokens> {
  return publicRequest("/api/v1/auth/login/otp/verify", { ...postWithCookie, body });
}

// ---- Who am I ----

export function getMe(signal?: AbortSignal): Promise<Me> {
  return authorizedRequest("/api/v1/me", { signal });
}

// ---- Forgot password (B4) ----

/** 202 the same with or without an account; `codeSentTo` is null for an email address. */
export type ForgotPasswordCodeSent = Omit<CodeSent, "codeSentTo"> & { codeSentTo: string | null };

export function forgotPasswordRequest(body: {
  identifier: string;
}): Promise<ForgotPasswordCodeSent> {
  return publicRequest("/api/v1/auth/password/forgot/request", { ...post, body });
}

/** The ticket for the reset (10 minutes). */
export function forgotPasswordVerify(body: {
  identifier: string;
  code: string;
}): Promise<VerifiedTicket> {
  return publicRequest("/api/v1/auth/password/forgot/verify", { ...post, body });
}

/** 204: stored, every login ended, nobody logged in. The user logs in with the new password. */
export function forgotPasswordReset(body: { ticket: string; newPassword: string }): Promise<void> {
  return publicRequest("/api/v1/auth/password/forgot/reset", { ...post, body });
}

// ---- Change password (D17) ----

/** 204: stored; every other login ended, this one stays. */
export function changePassword(body: {
  currentPassword: string;
  newPassword: string;
}): Promise<void> {
  return authorizedRequest("/api/v1/account/password", { ...post, body });
}
