"use client";

import { Check } from "lucide-react";
import { StepHeading } from "@/components/auth/form-parts";
import { ButtonLink } from "@/components/ui/button";
import { forgotPasswordText as text } from "@/content/login";
import { loginLink } from "@/lib/safe-next-path";

/**
 * Step 4 (D-B4, 2221:614): "Password updated" and "Go to login", keeping `next`. The reset did not
 * log anyone in.
 */
export function DoneStep({
  next,
  focusOnShow,
}: {
  next?: string;
  focusOnShow: boolean;
}) {
  return (
    // 120px from the top in Figma: 64px more than the other steps.
    <div className="flex flex-col gap-5 lg:pt-16">
      <span
        aria-hidden="true"
        className="flex size-22 items-center justify-center rounded-full bg-lavender-soft"
      >
        <span className="flex size-11 items-center justify-center rounded-full bg-coral text-white">
          <Check size={22} strokeWidth={3.2} absoluteStrokeWidth />
        </span>
      </span>
      <StepHeading title={text.done.title} focusOnShow={focusOnShow} />
      <p className="text-body-md text-muted">{text.done.text}</p>
      <ButtonLink href={loginLink(next)} fullWidth>
        {text.done.login}
      </ButtonLink>
    </div>
  );
}
