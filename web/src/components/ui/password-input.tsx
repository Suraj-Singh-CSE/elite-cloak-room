"use client";

import { useId, useState, type ComponentProps } from "react";
import { Eye, EyeOff } from "lucide-react";
import { cn } from "@/lib/cn";
import { Field, fieldAria, fieldBoxClasses, fieldTextClasses, type FieldProps } from "./field";

export type PasswordInputProps = Omit<ComponentProps<"input">, "prefix" | "size" | "type"> &
  Omit<FieldProps, "success"> & {
    /** Tells password managers whether to fill in or suggest a password. */
    autoComplete: "current-password" | "new-password";
  };

/** Password field with a button to show or hide what was typed. */
export function PasswordInput({
  id: idProp,
  label,
  optional,
  hint,
  error,
  disabled,
  className,
  "aria-describedby": describedBy,
  ...props
}: PasswordInputProps) {
  const [visible, setVisible] = useState(false);
  const generatedId = useId();
  const id = idProp ?? generatedId;
  const message = { hint, error };
  const Icon = visible ? EyeOff : Eye;

  return (
    <Field id={id} label={label} optional={optional} className={className} {...message}>
      <div className={cn("flex h-13 items-center", fieldBoxClasses(message))}>
        <input
          spellCheck={false}
          autoCapitalize="none"
          {...props}
          {...fieldAria(id, message, describedBy)}
          id={id}
          type={visible ? "text" : "password"}
          disabled={disabled}
          className={cn("h-full w-full min-w-0 rounded-md pl-4", fieldTextClasses)}
        />
        <button
          type="button"
          // The name stays the same; aria-pressed says whether the password is shown.
          aria-label={`Show ${label.toLowerCase()}`}
          aria-pressed={visible}
          aria-controls={id}
          disabled={disabled}
          onClick={() => setVisible(!visible)}
          className="mr-1 flex size-11 shrink-0 cursor-pointer items-center justify-center rounded-sm text-muted hover:text-navy disabled:cursor-not-allowed"
        >
          <Icon size={20} absoluteStrokeWidth aria-hidden="true" />
        </button>
      </div>
    </Field>
  );
}
