"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "@/components/auth/auth-provider";
import { CodeForm } from "@/components/auth/code-form";
import {
  BannerButton,
  FormNoticeBanner,
  noticeForError,
  secondsFromNow,
  WaitBanner,
  type FormNotice,
} from "@/components/auth/form-parts";
import { formatMaskedPhone } from "@/components/layout/site-navbar";
import { Banner } from "@/components/ui/banner";
import { Icon } from "@/components/ui/icon";
import { reasonMessages, statusMessages } from "@/content/auth-errors";
import { loginText } from "@/content/login";
import { isApiError, type ApiError } from "@/lib/api/api-error";
import {
  loginWithOtp,
  loginWithPassword,
  requestLoginOtp,
  type AccessTokens,
} from "@/lib/api/auth-api";
import { normaliseMobile } from "@/lib/identifiers";
import { safeNextPath } from "@/lib/safe-next-path";
import { useCountdown } from "@/lib/use-countdown";
import { LoginTabs, type LoginTab } from "./login-tabs";
import { OtpRequestForm } from "./otp-request-form";
import { PasswordForm, type PasswordErrors } from "./password-form";

/*
 * Login (D-B2) as state of one page: nothing typed here goes into the address.
 *
 * Password tab: loginWithPassword.   Code tab: requestLoginOtp → "Enter the code" → loginWithOtp.
 * Both: loginWithTokens, then `next` (checked with safeNextPath) or the home page.
 *
 * The password is kept only while it is typed and is cleared after every attempt, so it is not left
 * in the page.
 */

/** A code was sent to `phone` (10 digits). Times are in ms, from Date.now(). */
type CodeSent = { phone: string; codeSentTo: string; resendAt: number };

/** Password login is paused for the typed identifier: a countdown and "Log in with a code". */
type PasswordNotice =
  FormNotice | { type: "paused"; error: ApiError; until: number };

export type LoginFlowProps = {
  /** Where to go after login, already checked with safeNextPath. */
  next?: string;
  /** `next` continues a booking ("Book Now"): show D-B2's banner and its line. */
  booking: boolean;
};

export function LoginFlow({ next, booking }: LoginFlowProps) {
  const router = useRouter();
  const { status, loginWithTokens } = useAuth();
  const target = safeNextPath(next);

  const [tab, setTab] = useState<LoginTab>("password");
  const [moved, setMoved] = useState(false);
  const [backFromCode, setBackFromCode] = useState(false);

  const [identifier, setIdentifier] = useState("");
  const [password, setPassword] = useState("");
  const [passwordErrors, setPasswordErrors] = useState<PasswordErrors>({});
  const [passwordNotice, setPasswordNotice] = useState<PasswordNotice | null>(
    null,
  );

  const [mobile, setMobile] = useState("");
  const [mobileError, setMobileError] = useState<string>();
  const [codeSent, setCodeSent] = useState<CodeSent | null>(null);
  const [verifying, setVerifying] = useState(false);
  const [codeError, setCodeError] = useState<string>();
  const [otpNotice, setOtpNotice] = useState<FormNotice | null>(null);

  const [busy, setBusy] = useState(false);
  const [resending, setResending] = useState(false);
  // A ref as well as state: two quick clicks must not send two requests.
  const inFlight = useRef(false);
  // Set while logging in, so the redirect for logged-in visitors does not run first.
  const finishing = useRef(false);

  // A logged-in student has nothing to do here.
  useEffect(() => {
    if (status === "signed-in" && !finishing.current) router.replace(target);
  }, [status, target, router]);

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

  /** Keeps the tokens, loads the user and leaves for `next`. False if the user could not be loaded. */
  async function finish(tokens: AccessTokens): Promise<boolean> {
    const user = await loginWithTokens(tokens);
    if (!user) return false;
    router.replace(target);
    return true;
  }

  function showTab(nextTab: LoginTab) {
    setTab(nextTab);
    setMoved(true);
  }

  // ---- Password ----

  async function submitPassword(): Promise<PasswordErrors | undefined> {
    if (inFlight.current) return;
    const found: PasswordErrors = {};
    if (!identifier.trim())
      found.identifier = loginText.errors.identifierMissing;
    if (!password) found.password = loginText.errors.passwordMissing;
    if (Object.keys(found).length > 0) {
      setPasswordErrors(found);
      return found;
    }
    setPasswordErrors({});
    const typed = password;
    finishing.current = true;
    try {
      const loggedIn = await run(async () => {
        const tokens = await loginWithPassword({
          identifier: identifier.trim(),
          password: typed,
        });
        return finish(tokens);
      });
      if (!loggedIn) {
        finishing.current = false;
        setPasswordNotice({
          type: "error",
          error: new Error(statusMessages.fallback),
        });
      }
    } catch (error) {
      finishing.current = false;
      return handlePasswordError(error);
    } finally {
      // Never leave the password in the page.
      setPassword("");
    }
  }

  function handlePasswordError(error: unknown): PasswordErrors | undefined {
    const apiError = isApiError(error) ? error : undefined;
    switch (apiError?.reason) {
      case "wrong-credentials": {
        // One answer for an unknown account and a wrong password (D-B5, 1).
        const found = { password: reasonMessages["wrong-credentials"] };
        setPasswordErrors(found);
        setPasswordNotice(null);
        return found;
      }
      case "password-login-paused":
        setPasswordNotice(
          apiError.retryAfter !== undefined
            ? {
                type: "paused",
                error: apiError,
                until: secondsFromNow(apiError.retryAfter),
              }
            : { type: "error", error: apiError },
        );
        return;
      case "invalid-phone": {
        const found = { identifier: reasonMessages["identifier-invalid"] };
        setPasswordErrors(found);
        setPasswordNotice(null);
        return found;
      }
      default:
        // No "Try again": the password was cleared, so it has to be typed again anyway.
        setPasswordNotice(noticeForError(error, false));
    }
  }

  /** "Log in with a code": the code tab, with the number if one was typed. */
  function switchToCode() {
    const phone = normaliseMobile(identifier);
    if (phone && !mobile) setMobile(phone);
    showTab("otp");
  }

  // ---- Code: request ----

  async function requestCode(): Promise<string | undefined> {
    if (inFlight.current) return;
    if (!mobile.trim()) {
      setMobileError(loginText.errors.mobileMissing);
      return loginText.errors.mobileMissing;
    }
    const phone = normaliseMobile(mobile);
    if (!phone) {
      setMobileError(loginText.errors.mobileInvalid);
      return loginText.errors.mobileInvalid;
    }
    setMobileError(undefined);

    // Back from "Enter the code" with the same number while its code is fresh: no second code.
    if (
      codeSent &&
      codeSent.phone === phone &&
      codeSent.resendAt > Date.now()
    ) {
      setOtpNotice(null);
      setVerifying(true);
      setMoved(true);
      return;
    }

    try {
      const sent = await run(() => requestLoginOtp({ phone }));
      setCodeSent({
        phone,
        codeSentTo: sent.codeSentTo,
        resendAt: secondsFromNow(sent.resendAfter),
      });
      setCodeError(undefined);
      setOtpNotice(null);
      setVerifying(true);
      setMoved(true);
    } catch (error) {
      if (isApiError(error) && error.reason === "invalid-phone") {
        setMobileError(reasonMessages["invalid-phone"]);
        setOtpNotice(null);
        return reasonMessages["invalid-phone"];
      }
      setOtpNotice(noticeForError(error));
    }
  }

  function changeNumber() {
    setBackFromCode(true);
    setVerifying(false);
    setCodeError(undefined);
    setOtpNotice(null);
    setMoved(true);
  }

  // ---- Code: verify ----

  async function verifyCode(code: string): Promise<boolean> {
    if (inFlight.current || !codeSent) return false;
    const { phone } = codeSent;
    finishing.current = true;
    try {
      const loggedIn = await run(async () =>
        finish(await loginWithOtp({ phone, code })),
      );
      if (!loggedIn) {
        finishing.current = false;
        setOtpNotice({
          type: "error",
          error: new Error(statusMessages.fallback),
        });
      }
      return loggedIn;
    } catch (error) {
      finishing.current = false;
      if (
        isApiError(error) &&
        (error.reason === "code-not-accepted" || error.status === 400)
      ) {
        setCodeError(reasonMessages["code-not-accepted"]);
        setOtpNotice(null);
      } else {
        setOtpNotice(noticeForError(error));
      }
      return false;
    }
  }

  async function resendCode(): Promise<void> {
    if (inFlight.current || !codeSent) return;
    const { phone } = codeSent;
    try {
      const sent = await run(() => requestLoginOtp({ phone }), setResending);
      setCodeSent({
        phone,
        codeSentTo: sent.codeSentTo,
        resendAt: secondsFromNow(sent.resendAfter),
      });
      setCodeError(undefined);
      setOtpNotice({ type: "info", message: loginText.verify.resent });
    } catch (error) {
      if (
        isApiError(error) &&
        error.status === 429 &&
        error.retryAfter !== undefined
      ) {
        // Only "Resend" has to wait: its countdown shows how long; the code can still be typed.
        setCodeSent({
          ...codeSent,
          resendAt: secondsFromNow(error.retryAfter),
        });
        setOtpNotice({ type: "error", error });
        return;
      }
      setOtpNotice(noticeForError(error, false));
    }
  }

  const otpBlocked =
    useCountdown(otpNotice?.type === "wait" ? otpNotice.until : undefined) > 0;
  const passwordBlocked =
    useCountdown(
      passwordNotice?.type === "paused" || passwordNotice?.type === "wait"
        ? passwordNotice.until
        : undefined,
    ) > 0;

  if (tab === "otp" && verifying && codeSent) {
    return (
      <CodeForm
        text={{
          ...loginText.verify,
          codeIncomplete: loginText.errors.codeIncomplete,
        }}
        description={
          <p>
            {loginText.verify.sentTo}{" "}
            <span className="whitespace-nowrap">
              <strong className="font-bold text-ink">
                {formatMaskedPhone(codeSent.codeSentTo)}
              </strong>{" "}
              <button
                type="button"
                onClick={changeNumber}
                aria-label={loginText.verify.changeLabel}
                className="ml-1 cursor-pointer rounded-xs font-bold text-coral underline-offset-4 hover:underline"
              >
                {loginText.verify.change}
              </button>
            </span>
          </p>
        }
        resendAt={codeSent.resendAt}
        codeError={codeError}
        onClearCodeError={() => setCodeError(undefined)}
        onVerify={verifyCode}
        onResend={resendCode}
        onBack={changeNumber}
        busy={busy}
        resending={resending}
        blocked={otpBlocked}
        banner={
          <FormNoticeBanner
            notice={otpNotice}
            retryLabel={loginText.errors.retry}
          />
        }
        focusOnShow={moved}
      />
    );
  }

  return (
    <div className="flex flex-col gap-5">
      {booking && (
        <Banner tone="info" className="flex items-center gap-3 py-3.5">
          <Icon name="package" size={20} className="text-navy" />
          <span>{loginText.bookingBanner}</span>
        </Banner>
      )}
      <LoginTabs
        tab={tab}
        onChange={showTab}
        subtitle={booking ? loginText.subtitleBooking : loginText.subtitle}
        focusHeading={backFromCode}
      >
        {tab === "password" ? (
          <PasswordForm
            identifier={identifier}
            password={password}
            errors={passwordErrors}
            onIdentifierChange={(value) => {
              setIdentifier(value);
              setPasswordErrors((found) => ({
                ...found,
                identifier: undefined,
              }));
              // The pause belongs to the typed number or email; another one may be tried.
              if (passwordNotice?.type === "paused") setPasswordNotice(null);
            }}
            onPasswordChange={(value) => {
              setPassword(value);
              setPasswordErrors((found) => ({ ...found, password: undefined }));
            }}
            onSubmit={submitPassword}
            busy={busy}
            blocked={passwordBlocked}
            banner={
              passwordNotice?.type === "paused" ? (
                <WaitBanner
                  error={passwordNotice.error}
                  until={passwordNotice.until}
                >
                  <BannerButton onClick={switchToCode}>
                    {loginText.useCode}
                  </BannerButton>
                </WaitBanner>
              ) : (
                <FormNoticeBanner
                  notice={passwordNotice}
                  retryLabel={loginText.errors.retry}
                />
              )
            }
            next={next}
          />
        ) : (
          <OtpRequestForm
            mobile={mobile}
            error={mobileError}
            onChange={(value) => {
              setMobile(value);
              setMobileError(undefined);
            }}
            onSubmit={requestCode}
            busy={busy}
            blocked={otpBlocked}
            banner={
              <FormNoticeBanner
                notice={otpNotice}
                retryLabel={loginText.errors.retry}
                onRetry={() => void requestCode()}
              />
            }
            next={next}
          />
        )}
      </LoginTabs>
    </div>
  );
}
