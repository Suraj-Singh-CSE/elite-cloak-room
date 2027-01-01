"use client";

import { useId, useRef, useState, type FormEvent } from "react";
import NextLink from "next/link";
import { useRouter } from "next/navigation";
import { Banner } from "@/components/ui/banner";
import { Button } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { Modal, ModalCloseButton } from "@/components/ui/modal";
import { PasswordInput } from "@/components/ui/password-input";
import { passwordProblemLines, reasonMessages } from "@/content/auth-errors";
import { changePasswordText as text } from "@/content/login";
import { isApiError } from "@/lib/api/api-error";
import { changePassword } from "@/lib/api/auth-api";
import { cn } from "@/lib/cn";
import { checkPassword } from "@/lib/password-rules";
import {
  passwordStrength,
  type PasswordStrength,
} from "@/lib/password-strength";
import { prefetchFor, routes } from "@/lib/routes";
import { loginHref } from "@/lib/safe-next-path";
import { useCountdown } from "@/lib/use-countdown";
import { useAuth } from "./auth-provider";
import {
  FormNoticeBanner,
  noticeForError,
  type FormNotice,
} from "./form-parts";
import { PasswordChecklist } from "./password-checklist";

export type ChangePasswordDialogProps = {
  open: boolean;
  onClose: () => void;
  /** After the password was changed and the pop-up closed: show the D17 toast. */
  onChanged: () => void;
};

/**
 * "Change password" (D17, 2335:199), a modal pop-up for the dashboard: current password, new password
 * with its strength and the live checklist, confirmation, and the safety note. On success the API
 * has ended every other login; this one stays. The passwords live only in the pop-up's state and are
 * gone when it closes.
 */
export function ChangePasswordDialog({
  open,
  onClose,
  onChanged,
}: ChangePasswordDialogProps) {
  const titleId = useId();
  const [busy, setBusy] = useState(false);
  return (
    <Modal
      open={open}
      onClose={onClose}
      labelledBy={titleId}
      busy={busy}
      className="max-w-140"
    >
      <ChangePasswordForm
        titleId={titleId}
        onClose={onClose}
        onChanged={onChanged}
        busy={busy}
        setBusy={setBusy}
      />
    </Modal>
  );
}

type Field = "current" | "password" | "confirm";
type Errors = Partial<Record<Field, string>>;

/** The special banners of D17; the rest are FormNotices. */
type Notice = FormNotice | { type: "no-password" };

const strengthText: Record<PasswordStrength["level"], string> = {
  weak: text.strength.weak,
  fair: text.strength.fair,
  strong: text.strength.strong,
  "very-strong": text.strength.veryStrong,
};

const strengthColour: Record<
  PasswordStrength["level"],
  { bar: string; text: string }
> = {
  weak: { bar: "bg-error", text: "text-error" },
  fair: { bar: "bg-warning", text: "text-warning" },
  strong: { bar: "bg-success", text: "text-success" },
  "very-strong": { bar: "bg-success", text: "text-success" },
};

function StrengthBar({ password }: { password: string }) {
  const strength = passwordStrength(password);
  const colour = strengthColour[strength.level];
  return (
    <div className="flex items-center gap-1.5">
      {[1, 2, 3, 4].map((segment) => (
        <span
          key={segment}
          aria-hidden="true"
          className={cn(
            "h-1.5 flex-1 rounded-[3px]",
            password && segment <= strength.score ? colour.bar : "bg-line",
          )}
        />
      ))}
      <span
        className={cn(
          "w-19 text-right text-label leading-tight font-bold",
          colour.text,
        )}
      >
        {password && (
          <>
            <span className="sr-only">{text.strength.label}: </span>
            {strengthText[strength.level]}
          </>
        )}
      </span>
    </div>
  );
}

function ChangePasswordForm({
  titleId,
  onClose,
  onChanged,
  busy,
  setBusy,
}: {
  titleId: string;
  onClose: () => void;
  onChanged: () => void;
  busy: boolean;
  setBusy: (busy: boolean) => void;
}) {
  const router = useRouter();
  const { logout } = useAuth();
  const [current, setCurrent] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [errors, setErrors] = useState<Errors>({});
  const [notice, setNotice] = useState<Notice | null>(null);
  const [waitUntil, setWaitUntil] = useState<number>();
  const form = useRef<HTMLFormElement>(null);
  const inFlight = useRef(false);
  const checklistId = useId();

  const rules = checkPassword(password);
  const check = {
    length: rules.length,
    numberAndSymbol: rules.numberAndSymbol,
    notOld:
      password !== "" &&
      password.normalize("NFKC") !== current.normalize("NFKC"),
  };
  const matches = confirm !== "" && confirm === password;
  const blocked = useCountdown(waitUntil) > 0;

  function edited(field: Field) {
    setErrors((found) => ({ ...found, [field]: undefined }));
  }

  function focusField(field: Field) {
    form.current
      ?.querySelector<HTMLElement>(`[data-field="${field}"]`)
      ?.focus();
  }

  function validate(): Errors {
    const found: Errors = {};
    if (!current) found.current = text.errors.currentMissing;
    if (!password) found.password = text.errors.passwordMissing;
    else if (!rules.length || !rules.numberAndSymbol)
      found.password = text.errors.passwordRules;
    else if (!check.notOld) found.password = text.errors.sameAsCurrent;
    if (!confirm) found.confirm = text.errors.confirmMissing;
    else if (confirm !== password)
      found.confirm = text.errors.passwordsDontMatch;
    return found;
  }

  async function submit(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault();
    if (inFlight.current) return;
    const found = validate();
    setErrors(found);
    const first = (["current", "password", "confirm"] as const).find(
      (field) => found[field],
    );
    if (first) {
      focusField(first);
      return;
    }

    inFlight.current = true;
    setBusy(true);
    setNotice(null);
    try {
      await changePassword({ currentPassword: current, newPassword: password });
    } catch (error) {
      inFlight.current = false;
      setBusy(false);
      await handleError(error);
      return;
    }
    inFlight.current = false;
    setBusy(false);
    setCurrent("");
    setPassword("");
    setConfirm("");
    onClose();
    onChanged();
  }

  async function handleError(error: unknown) {
    if (!isApiError(error)) {
      setNotice(noticeForError(error));
      return;
    }
    switch (error.reason) {
      case "current-password-wrong":
        setCurrent("");
        setErrors({ current: reasonMessages["current-password-wrong"] });
        focusField("current");
        return;
      case "password-rules":
        setErrors({
          password:
            passwordProblemLines(error).join(" ") || text.errors.passwordRules,
        });
        focusField("password");
        return;
      case "no-password":
        setNotice({ type: "no-password" });
        return;
      case "login-ended": {
        // The login is over on the server: forget it here too, then log in again.
        const here = `${window.location.pathname}${window.location.search}`;
        await logout();
        router.replace(loginHref(here));
        return;
      }
      default: {
        const next = noticeForError(error);
        if (next.type === "wait") setWaitUntil(next.until);
        setNotice(next);
      }
    }
  }

  return (
    <form ref={form} noValidate onSubmit={(event) => void submit(event)}>
      <div className="flex items-start justify-between gap-4 border-b border-line px-6 pt-6 pb-4.5 sm:px-7">
        <div className="flex flex-col gap-1">
          <h2
            id={titleId}
            className="text-title leading-tight font-bold text-ink"
          >
            {text.title}
          </h2>
          <p className="text-body-sm leading-tight text-muted">
            {text.subtitle}
          </p>
        </div>
        <ModalCloseButton
          label={text.close}
          onClick={onClose}
          disabled={busy}
        />
      </div>

      <div className="flex flex-col gap-4.5 px-6 py-5.5 sm:px-7">
        <div className="flex flex-col gap-2">
          <PasswordInput
            data-field="current"
            data-autofocus
            variant="dashboard"
            label={text.current}
            autoComplete="current-password"
            maxLength={256}
            value={current}
            error={errors.current}
            onChange={(event) => {
              setCurrent(event.target.value);
              edited("current");
            }}
          />
          <NextLink
            href={routes.forgotPassword}
            prefetch={prefetchFor(routes.forgotPassword)}
            className="w-fit rounded-xs text-label leading-tight font-bold text-coral underline-offset-4 hover:underline"
          >
            {text.forgotCurrent}
          </NextLink>
        </div>

        <div className="flex flex-col gap-2">
          <PasswordInput
            data-field="password"
            variant="dashboard"
            label={text.password}
            autoComplete="new-password"
            maxLength={256}
            value={password}
            error={errors.password}
            aria-describedby={checklistId}
            onChange={(event) => {
              setPassword(event.target.value);
              edited("password");
            }}
          />
          <StrengthBar password={password} />
          <PasswordChecklist
            id={checklistId}
            check={check}
            lines={text.rules}
            label={text.rulesLabel}
            metText={text.ruleMet}
            notMetText={text.ruleNotMet}
          />
        </div>

        <PasswordInput
          data-field="confirm"
          variant="dashboard"
          label={text.confirm}
          autoComplete="new-password"
          maxLength={256}
          value={confirm}
          error={errors.confirm}
          success={
            matches ? (
              <>
                <span aria-hidden="true">✓&nbsp;</span>
                {text.passwordsMatch}
              </>
            ) : undefined
          }
          onChange={(event) => {
            setConfirm(event.target.value);
            edited("confirm");
          }}
        />

        <p className="flex items-start gap-2.5 rounded-md bg-page px-3.5 py-3 text-label text-muted">
          <Icon name="shield-outline" size={18} className="text-navy" />
          {text.safetyNote}
        </p>

        {notice?.type === "no-password" ? (
          <Banner>
            {reasonMessages["no-password"]}{" "}
            <NextLink
              href={routes.forgotPassword}
              prefetch={prefetchFor(routes.forgotPassword)}
              className="rounded-xs font-bold underline underline-offset-4"
            >
              {text.setPassword}
            </NextLink>
          </Banner>
        ) : (
          <FormNoticeBanner
            notice={notice}
            retryLabel={text.errors.retry}
            onRetry={() => form.current?.requestSubmit()}
          />
        )}
      </div>

      <div className="flex flex-col-reverse gap-3 border-t border-line px-6 pt-4 pb-5 sm:flex-row sm:justify-end sm:px-7">
        <button
          type="button"
          onClick={onClose}
          disabled={busy}
          className="h-12 cursor-pointer rounded-md px-5.5 text-body-md leading-tight font-bold text-muted hover:bg-page hover:text-navy disabled:cursor-not-allowed"
        >
          {text.cancel}
        </button>
        <Button
          type="submit"
          size="md"
          loading={busy}
          loadingText={text.submitting}
          disabled={blocked}
        >
          {text.submit}
        </Button>
      </div>
    </form>
  );
}
