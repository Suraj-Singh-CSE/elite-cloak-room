"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "@/components/auth/auth-provider";
import { passwordProblemLines, reasonMessages } from "@/content/auth-errors";
import { signUpText } from "@/content/sign-up";
import { isApiError, type ApiError, type FieldError } from "@/lib/api/api-error";
import { signUpComplete, signUpResend, signUpStart, signUpVerify } from "@/lib/api/auth-api";
import { routes } from "@/lib/routes";
import { withNextPath } from "@/lib/safe-next-path";
import { useCountdown } from "@/lib/use-countdown";
import { DetailsStep } from "./details-step";
import type { Notice } from "./parts";
import { PasswordStep, type PasswordErrors } from "./password-step";
import {
  emptyDetails,
  validateDetails,
  type DetailsErrors,
  type DetailsField,
  type DetailsValues,
} from "./validate";
import { VerifyStep } from "./verify-step";

/*
 * The three steps of sign-up (D-B1) as state of one page: nothing typed here goes into the address.
 *
 * 1. Details → signUpStart sends a code.   2. Code → signUpVerify gives a ticket.
 * 3. Password → signUpComplete makes the account and logs it in → /welcome.
 *
 * The ticket is kept only in this component's state. The password is sent only to signUpComplete.
 */

type Step = "details" | "verify" | "password";

/** A code was sent to `phone`. Times are in ms, from Date.now(). */
type CodeSent = { phone: string; codeSentTo: string; resendAt: number };
/** `phone` was verified: the ticket for step 3, once. */
type Verified = { phone: string; ticket: string; expiresAt: number };

const { errors: messages } = signUpText;

/** `until` (ms, from Date.now()) is still ahead. */
function notPassed(until: number): boolean {
  return until > Date.now();
}

/** A deadline `seconds` from now, in ms. */
function secondsFromNow(seconds: number): number {
  return Date.now() + seconds * 1000;
}

/** The text for a field the API refused, chosen by field, never the API's own text. */
const apiFieldMessages: Record<string, string> = {
  fullName: messages.fullNameLetters,
  phone: messages.mobileInvalid,
  email: messages.emailInvalid,
  password: messages.passwordRules,
  acceptedTerms: messages.terms,
  code: messages.codeIncomplete,
};

function detailsErrorsFrom(fieldErrors: FieldError[] | undefined): DetailsErrors {
  const found: DetailsErrors = {};
  for (const { field } of fieldErrors ?? []) {
    if (field === "fullName") found.fullName = apiFieldMessages.fullName;
    if (field === "phone") found.mobile = apiFieldMessages.phone;
    if (field === "email") found.email = apiFieldMessages.email;
  }
  return found;
}

export type SignUpFlowProps = {
  /** Where to continue after "Welcome", already checked with safeNextPath. */
  next?: string;
  /** The `referral` switch of the settings file. */
  referralEnabled: boolean;
};

export function SignUpFlow({ next, referralEnabled }: SignUpFlowProps) {
  const router = useRouter();
  const { status, loginWithTokens } = useAuth();

  const [step, setStep] = useState<Step>("details");
  const [moved, setMoved] = useState(false);
  const [details, setDetails] = useState<DetailsValues>(emptyDetails);
  const [detailsErrors, setDetailsErrors] = useState<DetailsErrors>({});
  const [codeSent, setCodeSent] = useState<CodeSent | null>(null);
  const [codeError, setCodeError] = useState<string>();
  const [verified, setVerified] = useState<Verified | null>(null);
  const [passwordErrors, setPasswordErrors] = useState<PasswordErrors>({});
  const [notice, setNotice] = useState<Notice | null>(null);
  const [busy, setBusy] = useState(false);
  const [resending, setResending] = useState(false);

  // A ref as well as state: two quick clicks must not send two requests.
  const inFlight = useRef(false);
  // Set while the account is being made, so the redirect for logged-in visitors does not win.
  const finishing = useRef(false);

  const waitLeft = useCountdown(notice?.type === "wait" ? notice.until : undefined);
  const blocked = notice?.type === "wait" && waitLeft > 0;

  // A logged-in student has nothing to do here.
  useEffect(() => {
    if (status === "signed-in" && !finishing.current) router.replace(next ?? routes.home);
  }, [status, next, router]);

  function goTo(nextStep: Step) {
    setStep(nextStep);
    setMoved(true);
  }

  /** Runs one API call at a time, with the loading state. */
  async function run<T>(call: () => Promise<T>, setLoading = setBusy): Promise<T> {
    inFlight.current = true;
    setLoading(true);
    try {
      return await call();
    } finally {
      inFlight.current = false;
      setLoading(false);
    }
  }

  /**
   * The banner for a refused call: a countdown for a 429, "Try again" when the API could not be
   * reached (`retryable` false for "Resend", whose own button tries again).
   */
  function noticeFor(error: unknown, retryable = true): Notice {
    if (isApiError(error)) {
      if (error.status === 429 && error.retryAfter !== undefined) {
        return { type: "wait", error, until: secondsFromNow(error.retryAfter) };
      }
      if (error.isNetworkError) return { type: "error", error, retryable };
    }
    return { type: "error", error };
  }

  function updateDetail(field: DetailsField, value: string) {
    setDetails((current) => ({ ...current, [field]: value }));
    if (detailsErrors[field]) setDetailsErrors((current) => ({ ...current, [field]: undefined }));
  }

  // ---- Step 1 ----

  async function submitDetails(): Promise<DetailsErrors | undefined> {
    if (inFlight.current) return;
    const checked = validateDetails(details);
    if (!checked.ok) {
      setDetailsErrors(checked.errors);
      return checked.errors;
    }
    setDetailsErrors({});
    const { phone, fullName, email } = checked.details;

    // Back from step 3 with the same number: the ticket still works.
    if (verified && verified.phone === phone && notPassed(verified.expiresAt)) {
      setNotice(null);
      goTo("password");
      return;
    }
    // Back from step 2 with the same number while its code is fresh: no second code.
    if (codeSent && codeSent.phone === phone && notPassed(codeSent.resendAt)) {
      setNotice(null);
      goTo("verify");
      return;
    }

    try {
      const sent = await run(() => signUpStart({ fullName, phone, email }));
      setCodeSent({
        phone,
        codeSentTo: sent.codeSentTo,
        resendAt: secondsFromNow(sent.resendAfter),
      });
      setVerified(null);
      setCodeError(undefined);
      setNotice(null);
      goTo("verify");
    } catch (error) {
      if (isApiError(error) && error.reason === "invalid-phone") {
        const found = { mobile: reasonMessages["invalid-phone"] };
        setDetailsErrors(found);
        setNotice(null);
        return found;
      }
      if (isApiError(error) && error.reason === "invalid") {
        const found = detailsErrorsFrom(error.fieldErrors);
        setDetailsErrors(found);
        setNotice(Object.keys(found).length > 0 ? null : noticeFor(error));
        return found;
      }
      setNotice(noticeFor(error));
    }
  }

  function backToDetails() {
    setNotice(null);
    setCodeError(undefined);
    setPasswordErrors({});
    goTo("details");
  }

  // ---- Step 2 ----

  async function verifyCode(code: string): Promise<boolean> {
    if (inFlight.current || !codeSent) return false;
    const { phone } = codeSent;
    try {
      const answer = await run(() => signUpVerify({ phone, code }));
      setVerified({ phone, ticket: answer.ticket, expiresAt: secondsFromNow(answer.validFor) });
      setCodeError(undefined);
      setNotice(null);
      goTo("password");
      return true;
    } catch (error) {
      if (isApiError(error) && (error.reason === "code-not-accepted" || error.status === 400)) {
        setCodeError(reasonMessages["code-not-accepted"]);
        setNotice(null);
      } else {
        setNotice(noticeFor(error));
      }
      return false;
    }
  }

  async function resendCode(): Promise<void> {
    if (inFlight.current || !codeSent) return;
    const { phone } = codeSent;
    try {
      const sent = await run(() => signUpResend({ phone }), setResending);
      setCodeSent({
        phone,
        codeSentTo: sent.codeSentTo,
        resendAt: secondsFromNow(sent.resendAfter),
      });
      setCodeError(undefined);
      setNotice({ type: "info", message: signUpText.verify.resent });
    } catch (error) {
      if (isApiError(error) && error.status === 429 && error.retryAfter !== undefined) {
        // Only "Resend" has to wait: its countdown shows how long, and the code can still be typed.
        setCodeSent({ ...codeSent, resendAt: secondsFromNow(error.retryAfter) });
        setNotice({ type: "error", error });
        return;
      }
      setNotice(noticeFor(error, false));
    }
  }

  // ---- Step 3 ----

  /** The API says the phone check is no longer valid: start again at step 1. */
  function verificationExpired() {
    setVerified(null);
    setCodeSent(null);
    setPasswordErrors({});
    setNotice({ type: "info", message: reasonMessages["verification-expired"] });
    goTo("details");
  }

  async function complete(input: { password: string; whatsappUpdates: boolean }): Promise<boolean> {
    if (inFlight.current) return false;
    if (!verified || !notPassed(verified.expiresAt)) {
      verificationExpired();
      return false;
    }
    const checked = validateDetails(details);
    if (!checked.ok || checked.details.phone !== verified.phone) {
      // Only possible if step 1 was changed without going through it again.
      backToDetails();
      return false;
    }
    const { fullName, email } = checked.details;
    finishing.current = true;
    try {
      await run(async () => {
        const tokens = await signUpComplete({
          ticket: verified.ticket,
          phone: verified.phone,
          fullName,
          email,
          password: input.password,
          acceptedTerms: true,
          whatsappUpdates: input.whatsappUpdates,
        });
        await loginWithTokens(tokens);
      });
      router.replace(withNextPath(routes.welcome, next));
      return true;
    } catch (error) {
      finishing.current = false;
      handleCompleteError(error);
      return false;
    }
  }

  function handleCompleteError(error: unknown) {
    const apiError: ApiError | undefined = isApiError(error) ? error : undefined;
    switch (apiError?.reason) {
      case "verification-expired":
        verificationExpired();
        return;
      case "phone-not-available":
        setNotice({ type: "phone-not-available" });
        return;
      case "email-not-available":
        // The ticket still works: fix the address in step 1, then come straight back.
        setNotice(null);
        setDetailsErrors({ email: reasonMessages["email-not-available"] });
        goTo("details");
        return;
      case "password-rules":
        setPasswordErrors({
          password: passwordProblemLines(apiError).join(" ") || messages.passwordRules,
        });
        setNotice(null);
        return;
      case "invalid": {
        const fields = new Set((apiError.fieldErrors ?? []).map(({ field }) => field));
        const found = detailsErrorsFrom(apiError.fieldErrors);
        if (Object.keys(found).length > 0) {
          setNotice(null);
          setDetailsErrors(found);
          goTo("details");
          return;
        }
        if (fields.has("ticket")) {
          verificationExpired();
          return;
        }
        setPasswordErrors({
          password: fields.has("password") ? apiFieldMessages.password : undefined,
          acceptedTerms: fields.has("acceptedTerms") ? apiFieldMessages.acceptedTerms : undefined,
        });
        setNotice(fields.size > 0 ? null : noticeFor(error));
        return;
      }
      default:
        setNotice(noticeFor(error));
    }
  }

  switch (step) {
    case "details":
      return (
        <DetailsStep
          values={details}
          errors={detailsErrors}
          onChange={updateDetail}
          onSubmit={submitDetails}
          busy={busy}
          blocked={blocked}
          notice={notice}
          next={next}
          focusOnShow={moved}
        />
      );
    case "verify":
      return codeSent ? (
        <VerifyStep
          codeSentTo={codeSent.codeSentTo}
          resendAt={codeSent.resendAt}
          codeError={codeError}
          onClearCodeError={() => setCodeError(undefined)}
          onVerify={verifyCode}
          onResend={resendCode}
          onChangeNumber={backToDetails}
          busy={busy}
          resending={resending}
          blocked={blocked}
          notice={notice}
          next={next}
          focusOnShow={moved}
        />
      ) : null;
    case "password":
      return verified ? (
        <PasswordStep
          phone={verified.phone}
          errors={passwordErrors}
          onSubmit={complete}
          onBack={backToDetails}
          busy={busy}
          blocked={blocked}
          notice={notice}
          next={next}
          referralEnabled={referralEnabled}
          focusOnShow={moved}
        />
      ) : null;
  }
}
