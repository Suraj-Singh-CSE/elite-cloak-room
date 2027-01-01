"use client";

import { useEffect, useRef, useState } from "react";
import { useAuth } from "@/components/auth/auth-provider";
import { CodeForm } from "@/components/auth/code-form";
import {
  FormNoticeBanner,
  noticeForError,
  secondsFromNow,
  type FormNotice,
} from "@/components/auth/form-parts";
import { formatMaskedPhone } from "@/components/layout/site-navbar";
import { passwordProblemLines, reasonMessages } from "@/content/auth-errors";
import { forgotPasswordText as text } from "@/content/login";
import { isApiError } from "@/lib/api/api-error";
import {
  forgotPasswordRequest,
  forgotPasswordReset,
  forgotPasswordVerify,
} from "@/lib/api/auth-api";
import { isEmailAddress, maskMobile, normaliseMobile } from "@/lib/identifiers";
import { useCountdown } from "@/lib/use-countdown";
import { DoneStep } from "./done-step";
import { RequestStep } from "./request-step";
import { ResetStep, type ResetErrors } from "./reset-step";

/*
 * "Forgot password" (D-B4) as state of one page: nothing typed here goes into the address.
 *
 * 1. Number or email → forgotPasswordRequest (the same answer for every identifier).
 * 2. Code → forgotPasswordVerify gives a ticket, kept only in this component's state.
 * 3. New password → forgotPasswordReset. A broken rule keeps the ticket; an expired one starts over.
 * 4. Done → "Go to login". The reset ended every login, so nobody is logged in.
 */

type Step = "request" | "verify" | "reset" | "done";

/**
 * A code was asked for `identifier` as sent to the API. `phone` is its 10 digits for a number;
 * `codeSentTo` the masked number, or null for an email address.
 */
type Requested = {
  identifier: string;
  phone?: string;
  codeSentTo: string | null;
  resendAt: number;
};
type Verified = { ticket: string; expiresAt: number };

export function ForgotPasswordFlow({ next }: { next?: string }) {
  const { status, logout } = useAuth();
  const [step, setStep] = useState<Step>("request");
  const [moved, setMoved] = useState(false);
  const [identifier, setIdentifier] = useState("");
  const [identifierError, setIdentifierError] = useState<string>();
  const [requested, setRequested] = useState<Requested | null>(null);
  const [codeError, setCodeError] = useState<string>();
  const [verified, setVerified] = useState<Verified | null>(null);
  const [resetErrors, setResetErrors] = useState<ResetErrors>({});
  const [notice, setNotice] = useState<FormNotice | null>(null);
  const [busy, setBusy] = useState(false);
  const [resending, setResending] = useState(false);
  const inFlight = useRef(false);

  const blocked =
    useCountdown(notice?.type === "wait" ? notice.until : undefined) > 0;

  // The reset ended every login, this browser's too: forget it here, so "Go to login" works.
  const wasSignedIn = status === "signed-in";
  useEffect(() => {
    if (step === "done" && wasSignedIn) void logout();
  }, [step, wasSignedIn, logout]);

  function goTo(nextStep: Step) {
    setStep(nextStep);
    setMoved(true);
  }

  async function run<T>(
    call: () => Promise<T>,
    setLoading = setBusy,
  ): Promise<T> {
    inFlight.current = true;
    setLoading(true);
    try {
      return await call();
    } finally {
      inFlight.current = false;
      setLoading(false);
    }
  }

  // ---- 1 · Number or email ----

  /** What is sent to the API: the 10 digits of a number, or the email address as typed. */
  function checkIdentifier(): { value: string; phone?: string } | string {
    const typed = identifier.trim();
    if (!typed) return text.errors.identifierMissing;
    if (typed.includes("@")) {
      return isEmailAddress(typed)
        ? { value: typed }
        : text.errors.identifierInvalid;
    }
    const phone = normaliseMobile(typed);
    return phone ? { value: phone, phone } : text.errors.identifierInvalid;
  }

  async function request(): Promise<string | undefined> {
    if (inFlight.current) return;
    const checked = checkIdentifier();
    if (typeof checked === "string") {
      setIdentifierError(checked);
      return checked;
    }
    setIdentifierError(undefined);

    // Back from step 2 with the same number or email while its code is fresh: no second code.
    if (
      requested &&
      requested.identifier === checked.value &&
      requested.resendAt > Date.now()
    ) {
      setNotice(null);
      goTo("verify");
      return;
    }

    try {
      const sent = await run(() =>
        forgotPasswordRequest({ identifier: checked.value }),
      );
      setRequested({
        identifier: checked.value,
        phone: checked.phone,
        codeSentTo: checked.phone
          ? (sent.codeSentTo ?? maskMobile(checked.phone))
          : null,
        resendAt: secondsFromNow(sent.resendAfter),
      });
      setVerified(null);
      setCodeError(undefined);
      setNotice(null);
      goTo("verify");
    } catch (error) {
      if (
        isApiError(error) &&
        (error.reason === "identifier-invalid" ||
          error.reason === "invalid-phone")
      ) {
        setIdentifierError(reasonMessages["identifier-invalid"]);
        setNotice(null);
        return reasonMessages["identifier-invalid"];
      }
      setNotice(noticeForError(error));
    }
  }

  function backToRequest() {
    setNotice(null);
    setCodeError(undefined);
    setResetErrors({});
    setVerified(null);
    goTo("request");
  }

  // ---- 2 · Code ----

  async function verify(code: string): Promise<boolean> {
    if (inFlight.current || !requested) return false;
    try {
      const answer = await run(() =>
        forgotPasswordVerify({ identifier: requested.identifier, code }),
      );
      setVerified({
        ticket: answer.ticket,
        expiresAt: secondsFromNow(answer.validFor),
      });
      setCodeError(undefined);
      setNotice(null);
      goTo("reset");
      return true;
    } catch (error) {
      if (
        isApiError(error) &&
        (error.reason === "code-not-accepted" || error.status === 400)
      ) {
        setCodeError(reasonMessages["code-not-accepted"]);
        setNotice(null);
      } else {
        setNotice(noticeForError(error));
      }
      return false;
    }
  }

  async function resend(): Promise<void> {
    if (inFlight.current || !requested) return;
    try {
      const sent = await run(
        () => forgotPasswordRequest({ identifier: requested.identifier }),
        setResending,
      );
      setRequested({
        ...requested,
        resendAt: secondsFromNow(sent.resendAfter),
      });
      setCodeError(undefined);
      setNotice({ type: "info", message: text.verify.resent });
    } catch (error) {
      if (
        isApiError(error) &&
        error.status === 429 &&
        error.retryAfter !== undefined
      ) {
        setRequested({
          ...requested,
          resendAt: secondsFromNow(error.retryAfter),
        });
        setNotice({ type: "error", error });
        return;
      }
      setNotice(noticeForError(error, false));
    }
  }

  // ---- 3 · New password ----

  function expired() {
    setVerified(null);
    setRequested(null);
    setResetErrors({});
    setNotice({ type: "info", message: text.reset.expired });
    goTo("request");
  }

  async function reset(newPassword: string): Promise<boolean> {
    if (inFlight.current) return false;
    if (!verified || verified.expiresAt <= Date.now()) {
      expired();
      return false;
    }
    try {
      await run(() =>
        forgotPasswordReset({ ticket: verified.ticket, newPassword }),
      );
      setVerified(null);
      setRequested(null);
      setNotice(null);
      goTo("done");
      return true;
    } catch (error) {
      const apiError = isApiError(error) ? error : undefined;
      if (apiError?.reason === "verification-expired") {
        expired();
      } else if (apiError?.reason === "password-rules") {
        // The ticket still works: choose another password.
        setResetErrors({
          password:
            passwordProblemLines(apiError).join(" ") ||
            text.errors.passwordRules,
        });
        setNotice(null);
      } else {
        setNotice(noticeForError(error));
      }
      return false;
    }
  }

  switch (step) {
    case "request":
      return (
        <RequestStep
          identifier={identifier}
          error={identifierError}
          onChange={(value) => {
            setIdentifier(value);
            setIdentifierError(undefined);
          }}
          onSubmit={request}
          busy={busy}
          blocked={blocked}
          banner={
            <FormNoticeBanner
              notice={notice}
              retryLabel={text.errors.retry}
              onRetry={() => void request()}
            />
          }
          next={next}
          focusOnShow={moved}
        />
      );
    case "verify":
      return requested ? (
        <CodeForm
          text={{
            ...text.verify,
            back: text.back,
            codeIncomplete: text.errors.codeIncomplete,
          }}
          description={
            <p>
              {requested.codeSentTo
                ? text.verify.sentToPhone(
                    formatMaskedPhone(requested.codeSentTo),
                  )
                : text.verify.sentToEmail}
            </p>
          }
          resendAt={requested.resendAt}
          codeError={codeError}
          onClearCodeError={() => setCodeError(undefined)}
          onVerify={verify}
          onResend={resend}
          onBack={backToRequest}
          busy={busy}
          resending={resending}
          blocked={blocked}
          banner={
            <FormNoticeBanner notice={notice} retryLabel={text.errors.retry} />
          }
          focusOnShow={moved}
        />
      ) : null;
    case "reset":
      return verified ? (
        <ResetStep
          phone={requested?.phone}
          username={requested?.identifier}
          errors={resetErrors}
          onSubmit={reset}
          onBack={backToRequest}
          busy={busy}
          blocked={blocked}
          banner={
            <FormNoticeBanner notice={notice} retryLabel={text.errors.retry} />
          }
          focusOnShow={moved}
        />
      ) : null;
    case "done":
      return <DoneStep next={next} focusOnShow={moved} />;
  }
}
