"use client";

import { useId, useRef, useState, type FormEvent } from "react";
import { PasswordChecklist } from "@/components/auth/password-checklist";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Link } from "@/components/ui/link";
import { PasswordInput } from "@/components/ui/password-input";
import { signUpText } from "@/content/sign-up";
import { checkPassword, passwordMeetsRules } from "@/lib/password-rules";
import { routes } from "@/lib/routes";
import { BackButton, NoticeBanner, StepHeader, type Notice } from "./parts";

const text = signUpText.password;
const { errors: messages } = signUpText;

export type PasswordField = "password" | "confirm" | "acceptedTerms";
export type PasswordErrors = Partial<Record<PasswordField, string>>;

export type PasswordStepProps = {
  /** The verified number, 10 digits: the password must not be it. */
  phone: string;
  /** Errors from the API, by field. */
  errors: PasswordErrors;
  /**
   * Creates the account. The password is passed only here, to be sent only to signUpComplete.
   * Resolves to true when the account exists (the flow then leaves the page).
   */
  onSubmit: (input: { password: string; whatsappUpdates: boolean }) => Promise<boolean>;
  onBack: () => void;
  busy: boolean;
  blocked: boolean;
  notice: Notice | null;
  next?: string;
  /** The `referral` switch of the settings file. */
  referralEnabled: boolean;
  focusOnShow: boolean;
};

/**
 * Step 3 (D-B1, 2217:28): password and confirmation with the live checklist, WhatsApp updates (off
 * by default) and the terms. The passwords live only in this step's state: they are gone when the
 * step is left.
 */
export function PasswordStep({
  phone,
  errors: apiErrors,
  onSubmit,
  onBack,
  busy,
  blocked,
  notice,
  next,
  referralEnabled,
  focusOnShow,
}: PasswordStepProps) {
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [whatsappUpdates, setWhatsappUpdates] = useState(false);
  const [acceptedTerms, setAcceptedTerms] = useState(false);
  const [referralOpen, setReferralOpen] = useState(false);
  const [referralCode, setReferralCode] = useState("");
  const [localErrors, setLocalErrors] = useState<PasswordErrors>({});
  const [editedSinceApiError, setEditedSinceApiError] = useState<PasswordErrors>({});
  const form = useRef<HTMLFormElement>(null);
  const checklistId = useId();

  const check = checkPassword(password, phone);
  const errors: PasswordErrors = {
    password:
      localErrors.password ?? (editedSinceApiError.password ? undefined : apiErrors.password),
    confirm: localErrors.confirm,
    acceptedTerms:
      localErrors.acceptedTerms ??
      (editedSinceApiError.acceptedTerms ? undefined : apiErrors.acceptedTerms),
  };

  function edited(field: PasswordField) {
    setLocalErrors((current) => ({ ...current, [field]: undefined }));
    setEditedSinceApiError((current) => ({ ...current, [field]: "edited" }));
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const found: PasswordErrors = {};
    if (!password) found.password = messages.passwordMissing;
    else if (!passwordMeetsRules(password, phone)) found.password = messages.passwordRules;
    if (!confirm) found.confirm = messages.confirmMissing;
    else if (confirm !== password) found.confirm = messages.passwordsDontMatch;
    if (!acceptedTerms) found.acceptedTerms = messages.terms;
    setLocalErrors(found);
    const first = (["password", "confirm", "acceptedTerms"] as const).find((field) => found[field]);
    if (first) {
      form.current?.querySelector<HTMLElement>(`[data-field="${first}"]`)?.focus();
      return;
    }
    setEditedSinceApiError({});
    const created = await onSubmit({ password, whatsappUpdates });
    if (created) {
      // The page changes next; forget the passwords now rather than when it does.
      setPassword("");
      setConfirm("");
    }
  }

  const filled = password !== "" && confirm !== "" && acceptedTerms;

  return (
    <form ref={form} noValidate onSubmit={handleSubmit} className="flex flex-col gap-5">
      <StepHeader step={3} title={text.title} focusOnShow={focusOnShow}>
        <p>{text.subtitle}</p>
      </StepHeader>

      {/* Tells password managers which account the new password belongs to. */}
      <input
        type="text"
        autoComplete="username"
        value={`+91${phone}`}
        readOnly
        hidden
        tabIndex={-1}
      />

      <PasswordInput
        data-field="password"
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
      <PasswordInput
        data-field="confirm"
        label={text.confirm}
        autoComplete="new-password"
        maxLength={256}
        value={confirm}
        error={errors.confirm}
        onChange={(event) => {
          setConfirm(event.target.value);
          edited("confirm");
        }}
      />

      <PasswordChecklist
        id={checklistId}
        check={check}
        lines={text.rules}
        label={text.rulesLabel}
        metText={text.ruleMet}
        notMetText={text.ruleNotMet}
      />

      {/*
       * Hidden while the `referral` switch is off. The API has no referral field yet: the code
       * belongs to pricing and checkout (Phase 4), which will read and check it.
       * TODO(Phase 4): send the code once the API accepts it.
       */}
      {referralEnabled &&
        (referralOpen ? (
          <Input
            label={text.referralCode}
            optional
            autoComplete="off"
            autoCapitalize="characters"
            spellCheck={false}
            maxLength={32}
            value={referralCode}
            onChange={(event) => setReferralCode(event.target.value)}
          />
        ) : (
          <button
            type="button"
            onClick={() => setReferralOpen(true)}
            aria-expanded={false}
            className="w-fit cursor-pointer rounded-xs text-body-sm leading-tight font-bold text-coral underline-offset-4 hover:underline"
          >
            + {text.referral}
          </button>
        ))}

      <Checkbox
        // One line as in Figma: the label is 20px wider than the form, and there is room beside it.
        className="lg:-mr-5"
        label={text.whatsapp}
        checked={whatsappUpdates}
        onChange={(event) => setWhatsappUpdates(event.target.checked)}
      />
      <Checkbox
        data-field="acceptedTerms"
        label={
          <>
            {/* New tabs, so that what was typed here is not lost. */}
            {text.termsBefore}{" "}
            <Link href={routes.terms} target="_blank">
              {text.terms}
              <span className="sr-only"> {text.newTab}</span>
            </Link>{" "}
            {text.termsAnd}{" "}
            <Link href={routes.privacy} target="_blank">
              {text.privacy}
              <span className="sr-only"> {text.newTab}</span>
            </Link>
          </>
        }
        checked={acceptedTerms}
        error={errors.acceptedTerms}
        onChange={(event) => {
          setAcceptedTerms(event.target.checked);
          edited("acceptedTerms");
        }}
      />

      <NoticeBanner notice={notice} next={next} onRetry={() => form.current?.requestSubmit()} />

      <Button
        type="submit"
        fullWidth
        loading={busy}
        loadingText={text.submitting}
        disabled={!filled || blocked}
      >
        {text.submit}
      </Button>

      <BackButton onClick={onBack} disabled={busy} />
    </form>
  );
}
