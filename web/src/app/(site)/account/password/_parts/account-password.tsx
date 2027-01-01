"use client";

import { useCallback, useState } from "react";
import { ChangePasswordDialog } from "@/components/auth/change-password-dialog";
import { RequireAuth } from "@/components/auth/require-auth";
import { Container } from "@/components/layout/container";
import { Card } from "@/components/ui/card";
import { Toast } from "@/components/ui/toast";
import {
  accountPasswordText as text,
  changePasswordText,
} from "@/content/login";

/** The card behind the pop-up, and the pop-up itself, open at first. */
function PasswordSettings() {
  const [open, setOpen] = useState(true);
  const [changed, setChanged] = useState(false);
  const close = useCallback(() => setOpen(false), []);
  const hideToast = useCallback(() => setChanged(false), []);

  return (
    <>
      <Card variant="elevated" className="max-w-95">
        <h1 className="text-lead leading-tight font-bold text-ink">
          {text.title}
        </h1>
        <div className="mt-3 flex items-center gap-4 border-t border-divider pt-3.5">
          <div className="flex min-w-0 flex-1 flex-col gap-0.5">
            <p className="text-body-md leading-tight font-bold text-ink">
              {text.passwordRow}
            </p>
            <p className="text-label leading-tight text-muted">
              {text.passwordHint}
            </p>
          </div>
          <button
            type="button"
            onClick={() => setOpen(true)}
            aria-haspopup="dialog"
            className="min-h-11 cursor-pointer rounded-xs text-label leading-tight font-bold text-coral underline-offset-4 hover:underline"
          >
            {text.change}
          </button>
        </div>
      </Card>
      <ChangePasswordDialog
        open={open}
        onClose={close}
        onChanged={() => setChanged(true)}
      />
      <Toast open={changed} onClose={hideToast}>
        {changePasswordText.updated}
      </Toast>
    </>
  );
}

export function AccountPassword() {
  return (
    <div className="bg-page">
      <Container className="py-10 lg:py-16">
        <RequireAuth>
          <PasswordSettings />
        </RequireAuth>
      </Container>
    </div>
  );
}
