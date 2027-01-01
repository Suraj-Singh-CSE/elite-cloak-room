"use client";

import { useEffect, useId, useRef } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "@/components/auth/auth-provider";
import { RequireAuth } from "@/components/auth/require-auth";
import { ButtonLink } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { welcomeText } from "@/content/sign-up";
import { firstName } from "@/lib/names";

export type WelcomeDialogProps = {
  /** Where the button leads: a checked `next`, or the home page. */
  target: string;
  /** `target` continues a booking: the button says "Continue booking", as in the design. */
  isBooking: boolean;
};

function WelcomeContent({ target, isBooking, titleId }: WelcomeDialogProps & { titleId: string }) {
  const { user } = useAuth();
  return (
    <>
      <span
        aria-hidden="true"
        className="flex rounded-full bg-lavender-soft p-5 text-heading-lg leading-tight"
      >
        🎉
      </span>
      <h2 id={titleId} className="text-heading-sm leading-tight font-bold text-ink">
        {welcomeText.title(firstName(user?.fullName ?? ""))}
      </h2>
      <p className="text-body-md leading-tight text-muted">{welcomeText.text}</p>
      <ButtonLink href={target} fullWidth>
        {isBooking ? welcomeText.continueBooking : welcomeText.continue}
      </ButtonLink>
      {/* TODO(Phase 4): "Go to my dashboard" (D-B7) once the dashboard exists. */}
    </>
  );
}

/**
 * The pop-up of D-B7 over the home page, shown only to a logged-in student (RequireAuth sends a
 * visitor to the login). It is a modal <dialog>: the page behind it cannot be reached, and Escape
 * goes on to `target` like the button.
 */
export function WelcomeDialog({ target, isBooking }: WelcomeDialogProps) {
  const dialog = useRef<HTMLDialogElement>(null);
  const router = useRouter();
  const titleId = useId();

  useEffect(() => {
    const element = dialog.current;
    if (element && !element.open) element.showModal();
  }, []);

  return (
    <dialog
      ref={dialog}
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        router.replace(target);
      }}
      className="m-auto w-[calc(100%_-_2.5rem)] max-w-120 flex-col items-center gap-4 rounded-3xl bg-white px-6 pt-10 pb-9 text-center text-ink shadow-popup backdrop:bg-overlay open:flex sm:px-10"
    >
      <RequireAuth
        loading={
          <p
            id={titleId}
            role="status"
            className="flex items-center gap-2.5 py-6 text-body-md leading-tight font-bold text-muted"
          >
            <Spinner className="text-navy" />
            {welcomeText.loading}
          </p>
        }
      >
        <WelcomeContent target={target} isBooking={isBooking} titleId={titleId} />
      </RequireAuth>
    </dialog>
  );
}
