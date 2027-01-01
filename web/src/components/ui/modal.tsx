"use client";

import { useEffect, useRef, type ReactNode, type RefObject } from "react";
import { cn } from "@/lib/cn";
import { Icon } from "./icon";

/**
 * Focuses `element`, or, when it cannot take the focus any more (a menu item of a menu that closed),
 * the button that opens the menu it was in (the one whose `aria-controls` names the menu).
 */
function returnFocus(element: HTMLElement) {
  if (element.isConnected) element.focus();
  if (document.activeElement === element) return;
  for (
    let holder = element.closest("[id]");
    holder;
    holder = holder.parentElement?.closest("[id]") ?? null
  ) {
    const trigger = document.querySelector(`[aria-controls~="${CSS.escape(holder.id)}"]`);
    if (trigger instanceof HTMLElement) {
      trigger.focus();
      if (document.activeElement === trigger) return;
    }
  }
}

export type ModalProps = {
  /** Shown as a modal while true. */
  open: boolean;
  /** Escape, a close button or Cancel: the parent sets `open` to false. */
  onClose: () => void;
  /** The id of the heading that names the pop-up. */
  labelledBy: string;
  /** The id of the text that describes it, if any. */
  describedBy?: string;
  /**
   * What takes the focus when it opens. By default the element with `data-autofocus`, otherwise the
   * first field or button.
   */
  initialFocus?: RefObject<HTMLElement | null>;
  /** While true (during a request), Escape does nothing. */
  busy?: boolean;
  className?: string;
  children: ReactNode;
};

/**
 * A pop-up over a dimmed page (D17, D18), built on the modal `<dialog>`: the page behind it cannot
 * be clicked, tabbed to or read by screen readers while it is open, and Escape closes it. When it
 * closes, the focus goes back to what had it before, such as the menu item that opened it.
 */
export function Modal({
  open,
  onClose,
  labelledBy,
  describedBy,
  initialFocus,
  busy = false,
  className,
  children,
}: ModalProps) {
  const dialog = useRef<HTMLDialogElement>(null);
  const opener = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const element = dialog.current;
    if (!element) return;
    if (open && !element.open) {
      opener.current =
        document.activeElement instanceof HTMLElement ? document.activeElement : null;
      element.showModal();
      const target =
        initialFocus?.current ??
        element.querySelector<HTMLElement>("[data-autofocus]") ??
        element.querySelector<HTMLElement>("input, button:not([disabled])");
      target?.focus();
    } else if (!open && element.open) {
      element.close();
    }
  }, [open, initialFocus]);

  // Back to the opener when it closes, by any way (also when the pop-up leaves the page).
  useEffect(() => {
    if (!open) return;
    return () => {
      const previous = opener.current;
      opener.current = null;
      if (previous) returnFocus(previous);
    };
  }, [open]);

  return (
    <dialog
      ref={dialog}
      aria-labelledby={labelledBy}
      aria-describedby={describedBy}
      onCancel={(event) => {
        // Escape: the parent decides, so the dialog and `open` never disagree.
        event.preventDefault();
        if (!busy) onClose();
      }}
      className={cn(
        "m-auto max-h-[calc(100dvh-2.5rem)] w-[calc(100%-2.5rem)] overflow-y-auto rounded-3xl bg-white text-ink shadow-modal backdrop:bg-overlay",
        className,
      )}
    >
      {open && children}
    </dialog>
  );
}

/** The round ✕ at the top right of a pop-up: 22px, with a 44px target. */
export function ModalCloseButton({
  label,
  onClick,
  disabled,
  className,
}: {
  label: string;
  onClick: () => void;
  disabled?: boolean;
  className?: string;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      onClick={onClick}
      disabled={disabled}
      className={cn(
        "-m-2.75 flex size-11 shrink-0 cursor-pointer items-center justify-center rounded-full text-muted hover:text-navy disabled:cursor-not-allowed",
        className,
      )}
    >
      <Icon name="x" size={22} />
    </button>
  );
}
