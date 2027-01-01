"use client";

import { useEffect, type ReactNode } from "react";
import { cn } from "@/lib/cn";

export type ToastProps = {
  /** Shown while true. */
  open: boolean;
  /** Called after `duration` ms, to hide it. */
  onClose: () => void;
  /** Default: 6 seconds. */
  duration?: number;
  className?: string;
  children: ReactNode;
};

/**
 * A short confirmation at the bottom right, such as "Password updated" (D17). It is announced
 * politely (`role="status"`, always on the page so that the text is read when it appears) and goes
 * away by itself; it never holds the only copy of something important.
 */
export function Toast({
  open,
  onClose,
  duration = 6000,
  className,
  children,
}: ToastProps) {
  useEffect(() => {
    if (!open) return;
    const timer = setTimeout(onClose, duration);
    return () => clearTimeout(timer);
  }, [open, onClose, duration]);

  return (
    <div
      role="status"
      className={cn(
        "fixed inset-x-5 bottom-5 z-50 flex justify-center sm:inset-x-auto sm:right-10 sm:bottom-10",
        className,
      )}
    >
      {open && (
        <p className="flex items-center gap-2.5 rounded-md bg-ink py-3.5 pr-5 pl-4 text-body-sm leading-tight font-medium text-white shadow-modal">
          <span
            aria-hidden="true"
            className="text-body font-bold text-success-on-dark"
          >
            ✓
          </span>
          {children}
        </p>
      )}
    </div>
  );
}
