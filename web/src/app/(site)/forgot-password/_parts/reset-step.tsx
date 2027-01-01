"use client";

import { useId, useRef, useState, type FormEvent, type ReactNode } from "react";
import { BackButton, StepHeading } from "@/components/auth/form-parts";
import { PasswordChecklist } from "@/components/auth/password-checklist";
import { Button } from "@/components/ui/button";
import { PasswordInput } from "@/components/ui/password-input";
import { forgotPasswordText as text } from "@/content/login";
import { checkPassword, passwordMeetsRules } from "@/lib/password-rules";

type Field = "password" | "confirm";
export type ResetErrors = Partial<Record<Field, string>>;

export type ResetStepProps = {
  /** The 10 digits, when a number was typed in step 1: the password must not be it. */
  phone?: string;
  /** What was typed in step 1, for password managers. */
  username?: string;
  /** Errors from the API. */
  errors: ResetErrors;
  /** Saves the password. Resolves to true when it was stored. */
  onSubmit: (password: string) => Promise<boolean>;
  onBack: () => void;
  busy: boolean;
  blocked: boolean;
  banner: ReactNode;
  focusOnShow: boolean;
};

/**
 * Step 3 (D-B4, 2221:506): the new password and its confirmation, with the live checklist of the
 * rules. The design's one-line hint is replaced by the checklist of sign-up, which lists every rule.
 * The passwords live only in this step's state.
 */
export function ResetStep({
  phone,
  username,
  errors: apiErrors,
  onSubmit,
  onBack,
  busy,
  blocked,
  banner,
  focusOnShow,
}: ResetStepProps) {
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [localErrors, setLocalErrors] = useState<ResetErrors>({});
  const [edited, setEdited] = useState(false);
  const form = useRef<HTMLFormElement>(null);
  const checklistId = useId();

  const errors: ResetErrors = {
    password: localErrors.password ?? (edited ? undefined : apiErrors.password),
    confirm: localErrors.confirm,
  };

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const found: ResetErrors = {};
    if (!password) found.password = text.errors.passwordMissing;
    else if (!passwordMeetsRules(password, phone))
      found.password = text.errors.passwordRules;
    if (!confirm) found.confirm = text.errors.confirmMissing;
    else if (confirm !== password)
      found.confirm = text.errors.passwordsDontMatch;
    setLocalErrors(found);
    const first = (["password", "confirm"] as const).find(
      (field) => found[field],
    );
    if (first) {
      form.current
        ?.querySelector<HTMLElement>(`[data-field="${first}"]`)
        ?.focus();
      return;
    }
    setEdited(false);
    const saved = await onSubmit(password);
    if (saved) {
      setPassword("");
      setConfirm("");
    } else {
      form.current
        ?.querySelector<HTMLElement>(`[data-field="password"]`)
        ?.focus();
    }
  }

  return (
    <form
      ref={form}
      noValidate
      onSubmit={handleSubmit}
      className="flex flex-col gap-5"
    >
      <StepHeading title={text.reset.title} focusOnShow={focusOnShow}>
        <p>{text.reset.subtitle}</p>
      </StepHeading>

      {/* Tells password managers which account the new password belongs to. */}
      {username && (
        <input
          type="text"
          autoComplete="username"
          value={username}
          readOnly
          hidden
          tabIndex={-1}
        />
      )}

      <PasswordInput
        data-field="password"
        label={text.reset.password}
        autoComplete="new-password"
        maxLength={256}
        value={password}
        error={errors.password}
        aria-describedby={checklistId}
        onChange={(event) => {
          setPassword(event.target.value);
          setLocalErrors((current) => ({ ...current, password: undefined }));
          setEdited(true);
        }}
      />
      <PasswordInput
        data-field="confirm"
        label={text.reset.confirm}
        autoComplete="new-password"
        maxLength={256}
        value={confirm}
        error={errors.confirm}
        onChange={(event) => {
          setConfirm(event.target.value);
          setLocalErrors((current) => ({ ...current, confirm: undefined }));
        }}
      />

      <PasswordChecklist
        id={checklistId}
        check={checkPassword(password, phone)}
        lines={text.reset.rules}
        label={text.reset.rulesLabel}
        metText={text.reset.ruleMet}
        notMetText={text.reset.ruleNotMet}
      />

      {banner}

      <Button
        type="submit"
        fullWidth
        loading={busy}
        loadingText={text.reset.submitting}
        disabled={password === "" || confirm === "" || blocked}
      >
        {text.reset.submit}
      </Button>

      <BackButton onClick={onBack} disabled={busy}>
        {text.back}
      </BackButton>
    </form>
  );
}
