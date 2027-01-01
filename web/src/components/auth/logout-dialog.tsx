"use client";

import { useId, useState } from "react";
import { Banner } from "@/components/ui/banner";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Icon } from "@/components/ui/icon";
import { Modal, ModalCloseButton } from "@/components/ui/modal";
import { messageForError } from "@/content/auth-errors";
import { logoutText } from "@/content/login";
import { useAuth } from "./auth-provider";

export type LogoutDialogProps = {
  open: boolean;
  onClose: () => void;
  /** After the logout worked, such as going to the home page. */
  onLoggedOut: () => void;
};

/**
 * "Log out?" (D18, 2335:430): "Stay logged in" closes it; "Log out" ends this login, or every login
 * of the student when "Log out from all devices" is ticked. If logging out everywhere fails, it says
 * so and stays open: the student is still logged in.
 */
export function LogoutDialog({
  open,
  onClose,
  onLoggedOut,
}: LogoutDialogProps) {
  const titleId = useId();
  const textId = useId();
  return (
    <Modal
      open={open}
      onClose={onClose}
      labelledBy={titleId}
      describedBy={textId}
      className="max-w-115"
    >
      <LogoutContent
        titleId={titleId}
        textId={textId}
        onClose={onClose}
        onLoggedOut={onLoggedOut}
      />
    </Modal>
  );
}

function LogoutContent({
  titleId,
  textId,
  onClose,
  onLoggedOut,
}: {
  titleId: string;
  textId: string;
  onClose: () => void;
  onLoggedOut: () => void;
}) {
  const { logout, logoutAll } = useAuth();
  const [allDevices, setAllDevices] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);

  async function confirm() {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      if (allDevices) await logoutAll();
      else await logout();
    } catch (failure) {
      // Only logoutAll throws: nothing was ended, so the student stays logged in here.
      setError(failure);
      setBusy(false);
      return;
    }
    onLoggedOut();
  }

  return (
    <>
      <div className="flex justify-end pt-4 pr-4">
        <ModalCloseButton
          label={logoutText.close}
          onClick={onClose}
          disabled={busy}
        />
      </div>
      <div className="flex flex-col items-center gap-3 px-6 pb-2 text-center sm:px-8">
        {/* The two colours of D18's icon: a navy door and a coral arrow. */}
        <span
          aria-hidden="true"
          className="flex size-16 items-center justify-center rounded-full bg-lavender-soft"
        >
          <Icon
            name="log-out"
            size={24}
            className="text-coral [&>path:last-child]:stroke-navy"
          />
        </span>
        <h2
          id={titleId}
          className="text-title leading-tight font-bold text-ink"
        >
          {logoutText.title}
        </h2>
        <p id={textId} className="text-body-md leading-[23px] text-muted">
          {logoutText.text}
        </p>
        <div className="w-full rounded-md bg-page px-3.5 py-2 text-left">
          <Checkbox
            checked={allDevices}
            disabled={busy}
            onChange={(event) => setAllDevices(event.target.checked)}
            label={
              <>
                <span className="block text-body-sm leading-tight font-bold text-ink">
                  {logoutText.allDevices}
                </span>
                <span className="mt-0.5 block text-caption leading-tight text-muted">
                  {logoutText.allDevicesHint}
                </span>
              </>
            }
          />
        </div>
        {error !== null && (
          <Banner className="text-left">{messageForError(error)}</Banner>
        )}
      </div>
      <div className="flex flex-col-reverse gap-3 px-6 pt-5 pb-7 sm:flex-row sm:px-8">
        <Button
          variant="outline"
          size="md"
          className="sm:flex-1"
          fullWidth
          // The safe choice has the focus first.
          data-autofocus
          onClick={onClose}
          disabled={busy}
        >
          {logoutText.stay}
        </Button>
        <Button
          size="md"
          className="sm:flex-1"
          fullWidth
          loading={busy}
          loadingText={logoutText.loggingOut}
          onClick={() => void confirm()}
        >
          {logoutText.logout}
        </Button>
      </div>
    </>
  );
}
