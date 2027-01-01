"use client";

import { useId, useState, type ComponentProps } from "react";
import { Eye, EyeOff } from "lucide-react";
import { cn } from "@/lib/cn";
import {
  Field,
  fieldAria,
  fieldBoxClasses,
  fieldTextClasses,
  type FieldProps,
  type FieldVariant,
} from "./field";

export type PasswordInputProps = Omit<ComponentProps<"input">, "prefix" | "size" | "type"> &
  FieldProps & {
    /** dashboard: 14px bold labels and a 50px field, as in the dashboard and its pop-ups (D17). */
    variant?: FieldVariant;
    /** Tells password managers whether to fill in or suggest a password. */
    autoComplete: "current-password" | "new-password";
  };

/**
 * Password field with a button to show or hide what was typed. `success` marks a confirmation that
 * matches.
 */
export function PasswordInput({
  id: idProp,
  label,
  optional,
  hint,
  error,
  success,
  variant = "default",
  disabled,
  className,
  "aria-describedby": describedBy,
  ...props
}: PasswordInputProps) {
  const [visible, setVisible] = useState(false);
  const generatedId = useId();
  const id = idProp ?? generatedId;
  const message = { hint, error, success };
  const Icon = visible ? EyeOff : Eye;

  return (
    <Field
      id={id}
      label={label}
      optional={optional}
      variant={variant}
      className={className}
      {...message}
    >
      {/* 52px on the account screens, 50px in the dashboard, as in Figma. */}
      <div
        className={cn(
          "flex items-center",
          variant === "dashboard" ? "h-12.5" : "h-13",
          fieldBoxClasses(message),
        )}
      >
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
