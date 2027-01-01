"use client";

import { useRef, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { signUpText } from "@/content/sign-up";
import { LoginPrompt, NoticeBanner, StepHeader, type Notice } from "./parts";
import type { DetailsErrors, DetailsField, DetailsValues } from "./validate";

const text = signUpText.details;
const fieldOrder: DetailsField[] = ["fullName", "mobile", "email"];

export type DetailsStepProps = {
  values: DetailsValues;
  errors: DetailsErrors;
  onChange: (field: DetailsField, value: string) => void;
  /** Resolves to the errors found, so the first field with one can take the focus. */
  onSubmit: () => Promise<DetailsErrors | undefined>;
  busy: boolean;
  /** A 429 is counting down. */
  blocked: boolean;
  notice: Notice | null;
  next?: string;
  focusOnShow: boolean;
};

/**
 * Step 1 (D-B1, 2215:355): name, mobile number and, optionally, an email address. "Continue"
 * sends the code. "Continue with Google" is not shown while the googleLogin switch is off.
 */
export function DetailsStep({
  values,
  errors,
  onChange,
  onSubmit,
  busy,
  blocked,
  notice,
  next,
  focusOnShow,
}: DetailsStepProps) {
  const form = useRef<HTMLFormElement>(null);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const found = await onSubmit();
    const first = found && fieldOrder.find((field) => found[field]);
    if (first) form.current?.querySelector<HTMLElement>(`[data-field="${first}"]`)?.focus();
  }

  const filled = values.fullName.trim() !== "" && values.mobile.trim() !== "";

  return (
    // The fields have no `name`: a submit before JavaScript has loaded sends nothing anywhere.
    <form ref={form} noValidate onSubmit={handleSubmit} className="flex flex-col gap-5">
      <StepHeader step={1} title={text.title} focusOnShow={focusOnShow}>
        <p>{text.subtitle}</p>
      </StepHeader>

      <Input
        data-field="fullName"
        label={text.fullName}
        autoComplete="name"
        autoCapitalize="words"
        maxLength={200}
        value={values.fullName}
        error={errors.fullName}
        onChange={(event) => onChange("fullName", event.target.value)}
      />
      <Input
        data-field="mobile"
        label={text.mobile}
        type="tel"
        prefix="+91"
        autoComplete="tel-national"
        inputMode="numeric"
        maxLength={20}
        value={values.mobile}
        error={errors.mobile}
        onChange={(event) => onChange("mobile", event.target.value)}
      />
      <Input
        data-field="email"
        label={text.email}
        optional
        type="email"
        autoComplete="email"
        spellCheck={false}
        maxLength={254}
        value={values.email}
        error={errors.email}
        onChange={(event) => onChange("email", event.target.value)}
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

      <LoginPrompt next={next} />
    </form>
  );
}
