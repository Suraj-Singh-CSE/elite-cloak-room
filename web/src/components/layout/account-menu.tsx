"use client";

import { useEffect, useId, useRef, useState } from "react";
import { usePathname } from "next/navigation";
import { Icon } from "@/components/ui/icon";
import { firstName, initials } from "@/lib/names";
import { AccountMenuItems, type AccountProps } from "./account-menu-items";

/** Button with the student's initials and first name, which opens the account menu. */
export function AccountMenu({ user, onLogout }: AccountProps) {
  const shortName = firstName(user.name) || "Account";
  const [open, setOpen] = useState(false);
  const panelId = useId();
  const wrapperRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);

  // Close when the page changes, also with the browser's back button.
  const pathname = usePathname();
  const [lastPathname, setLastPathname] = useState(pathname);
  if (pathname !== lastPathname) {
    setLastPathname(pathname);
    setOpen(false);
  }

  useEffect(() => {
    if (!open) return;

    const closeOnOutsideClick = (event: PointerEvent) => {
      if (!wrapperRef.current?.contains(event.target as Node)) setOpen(false);
    };
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      setOpen(false);
      buttonRef.current?.focus();
    };
    document.addEventListener("pointerdown", closeOnOutsideClick);
    document.addEventListener("keydown", closeOnEscape);
    return () => {
      document.removeEventListener("pointerdown", closeOnOutsideClick);
      document.removeEventListener("keydown", closeOnEscape);
    };
  }, [open]);

  return (
    <div
      ref={wrapperRef}
      className="relative"
      onBlur={(event) => {
        const next = event.relatedTarget;
        if (next && !event.currentTarget.contains(next)) setOpen(false);
      }}
    >
      <button
        ref={buttonRef}
        type="button"
        aria-label={`${shortName}, account menu`}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen(!open)}
        className="flex h-12.5 cursor-pointer items-center gap-2.5 rounded-full border border-line bg-white py-1.5 pr-3.5 pl-1.5 text-navy transition-colors hover:bg-page"
      >
        <span
          aria-hidden="true"
          className="flex size-9 shrink-0 items-center justify-center rounded-full bg-coral text-body-sm leading-tight font-bold text-white"
        >
          {initials(user.name) || <Icon name="user" size={18} />}
        </span>
        <span className="max-w-28 truncate text-body-md leading-tight font-bold">
          {shortName}
        </span>
        <Icon name="chevron-down" size={16} />
      </button>

      <div
        id={panelId}
        hidden={!open}
        onClick={(event) => {
          if ((event.target as Element).closest("a, button")) setOpen(false);
        }}
        className="absolute top-full right-0 z-10 mt-2 w-60 rounded-xl bg-white py-2 shadow-menu"
      >
        <AccountMenuItems user={user} onLogout={onLogout} />
      </div>
    </div>
  );
}
