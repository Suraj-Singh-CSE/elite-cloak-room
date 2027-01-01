import {
  isErrorReason,
  type ErrorReason,
  type PasswordProblemReason,
  type PasswordRule,
} from "./error-reasons";

/** One field that is not valid, from `errors` of a 400 (`reason: invalid`). Never the value. */
export type FieldError = { field: string; message: string };

/** One broken password rule, from `problems` of a 422 (`reason: password-rules`). */
export type PasswordProblem = {
  reason: PasswordProblemReason | string;
  rule: string;
  message: string;
};

export type ApiErrorInit = {
  status: number;
  reason?: ErrorReason;
  detail: string;
  retryAfter?: number;
  fieldErrors?: FieldError[];
  passwordProblems?: PasswordProblem[];
  visit?: VisitKind;
  requestId?: string;
};

/** Which visit a `slot-*` error of the booking API is about. */
export type VisitKind = "PICKUP" | "RETURN";

/**
 * A failed API call. `status` is 0 when the API could not be reached at all (offline, blocked, or
 * the server is down). Show a message chosen by `reason`, then by `status`
 * (`messageForError` in src/content/auth-errors.ts); `detail` is the API's fixed English text, for
 * logs and as a last resort.
 */
export class ApiError extends Error {
  readonly status: number;
  readonly reason?: ErrorReason;
  readonly detail: string;
  /** Seconds to wait before trying again, from `Retry-After` or the body's `retryAfter`. */
  readonly retryAfter?: number;
  readonly fieldErrors?: FieldError[];
  readonly passwordProblems?: PasswordProblem[];
  /** The visit that a `slot-*` error of the booking API is about. */
  readonly visit?: VisitKind;
  /** Quote it to support; it is also in the API's log. */
  readonly requestId?: string;

  constructor(init: ApiErrorInit) {
    super(init.reason ? `${init.status} ${init.reason}` : `API error ${init.status}`);
    this.name = "ApiError";
    this.status = init.status;
    this.reason = init.reason;
    this.detail = init.detail;
    this.retryAfter = init.retryAfter;
    this.fieldErrors = init.fieldErrors;
    this.passwordProblems = init.passwordProblems;
    this.visit = init.visit;
    this.requestId = init.requestId;
  }

  /** The API could not be reached. */
  get isNetworkError(): boolean {
    return this.status === 0;
  }
}

export function isApiError(value: unknown): value is ApiError {
  return value instanceof ApiError;
}

/** Longest wait we accept from the API: one day. A larger or odd value is treated as absent. */
const maxRetryAfterSeconds = 24 * 60 * 60;

/**
 * Seconds from a `Retry-After` header: delta-seconds ("30"), or an HTTP date, counted from `now`.
 * Anything else, a negative or a huge value gives undefined.
 */
export function parseRetryAfter(
  value: string | null | undefined,
  now = Date.now(),
): number | undefined {
  if (value == null) return undefined;
  const text = value.trim();
  if (/^\d{1,9}$/.test(text)) {
    const seconds = Number(text);
    return seconds <= maxRetryAfterSeconds ? seconds : undefined;
  }
  // An HTTP date always names a weekday and "GMT"; Date.parse alone accepts too much.
  if (!/^[A-Z][a-z]{2}, \d{2} [A-Z][a-z]{2} \d{4} \d{2}:\d{2}:\d{2} GMT$/.test(text))
    return undefined;
  const at = Date.parse(text);
  if (Number.isNaN(at)) return undefined;
  const seconds = Math.max(0, Math.ceil((at - now) / 1000));
  return seconds <= maxRetryAfterSeconds ? seconds : undefined;
}

function retryAfterFromBody(value: unknown): number | undefined {
  return typeof value === "number" &&
    Number.isInteger(value) &&
    value >= 0 &&
    value <= maxRetryAfterSeconds
    ? value
    : undefined;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function fieldErrorsFrom(value: unknown): FieldError[] | undefined {
  if (!Array.isArray(value)) return undefined;
  const errors = value.filter(
    (entry): entry is FieldError =>
      isRecord(entry) && typeof entry.field === "string" && typeof entry.message === "string",
  );
  return errors.map(({ field, message }) => ({ field, message }));
}

function passwordProblemsFrom(value: unknown): PasswordProblem[] | undefined {
  if (!Array.isArray(value)) return undefined;
  const problems = value.filter(
    (entry): entry is PasswordProblem =>
      isRecord(entry) &&
      typeof entry.reason === "string" &&
      typeof entry.rule === "string" &&
      typeof entry.message === "string",
  );
  return problems.map(({ reason, rule, message }) => ({ reason, rule, message }));
}

/** Fallback text when the body is not problem JSON, e.g. from a proxy in front of the API. */
const fallbackDetail = "The request could not be handled.";

/**
 * Turns an error response into an ApiError. Reads RFC 9457 problem JSON when the body is JSON; an
 * unknown `reason` is dropped (the status still tells what happened), so a newer backend cannot make
 * the website show an unmapped key.
 */
export async function apiErrorFromResponse(response: Response): Promise<ApiError> {
  let body: unknown;
  const type = response.headers.get("content-type") ?? "";
  if (/\bjson\b/i.test(type)) {
    try {
      body = await response.json();
    } catch {
      body = undefined;
    }
  }
  const problem = isRecord(body) ? body : {};
  const reason = isErrorReason(problem.reason) ? problem.reason : undefined;
  return new ApiError({
    status: response.status,
    reason,
    detail: typeof problem.detail === "string" ? problem.detail : fallbackDetail,
    retryAfter:
      parseRetryAfter(response.headers.get("retry-after")) ??
      retryAfterFromBody(problem.retryAfter),
    fieldErrors: fieldErrorsFrom(problem.errors),
    passwordProblems: passwordProblemsFrom(problem.problems),
    visit: problem.visit === "PICKUP" || problem.visit === "RETURN" ? problem.visit : undefined,
    requestId: typeof problem.requestId === "string" ? problem.requestId : undefined,
  });
}

export function networkError(): ApiError {
  return new ApiError({ status: 0, detail: "The server could not be reached." });
}

export type { PasswordRule };
