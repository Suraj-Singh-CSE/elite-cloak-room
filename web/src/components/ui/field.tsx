import type { ReactNode } from "react";
import { CircleAlert } from "lucide-react";
import { cn } from "@/lib/cn";

/** Props shared by Input, PasswordInput and Textarea. */
export type FieldProps = {
  label: string;
  /** Adds "(optional)" to the label. The design marks optional fields, not required ones. */
  optional?: boolean;
  /** Help text. Replaced by the error or success message when there is one. */
  hint?: string;
  error?: string;
  /** Text, or text with a mark such as "✓" hidden from screen readers. */
  success?: ReactNode;
};

/**
 * default: the account screens (13px grey labels). dashboard: the student dashboard and its pop-ups,
 * such as D17 (14px bold dark labels).
 */
export type FieldVariant = "default" | "dashboard";

type MessageProps = Pick<FieldProps, "hint" | "error" | "success">;

const messageId = (id: string) => `${id}-message`;

/** The attributes that tell screen readers about a field's message and error. */
export function fieldAria(
  id: string,
  { hint, error, success }: MessageProps,
  ...otherIds: (string | false | undefined)[]
) {
  const describedBy = [...otherIds, (error || success || hint) && messageId(id)];
  return {
    "aria-invalid": error ? true : undefined,
    "aria-describedby": describedBy.filter(Boolean).join(" ") || undefined,
  };
}

/** Classes for the box around a text field. The 1.5px lines are drawn as in button.tsx. */
export function fieldBoxClasses({ error, success }: MessageProps) {
  return cn(
    "rounded-md border bg-white inset-ring-[0.5px] has-[:is(input,textarea):disabled]:bg-page",
    error || success
      ? "outline-offset-2 outline-navy has-[:is(input,textarea):focus-visible]:outline-2"
      : "border-line inset-ring-transparent has-[:is(input,textarea):focus]:border-navy has-[:is(input,textarea):focus]:inset-ring-navy",
    error && "border-error inset-ring-error",
    !error && Boolean(success) && "border-success inset-ring-success",
  );
}

/*
 * 16px on phones, because iOS zooms in when a field has smaller text. The focus ring is off here
 * because the box around the field shows the focus.
 */
export const fieldTextClasses =
  "text-body text-ink outline-hidden focus-visible:ring-0 placeholder:text-faint disabled:cursor-not-allowed disabled:opacity-100 sm:text-body-md";

/** The error, success or help text under a field. */
export function FieldMessage({ id, hint, error, success }: MessageProps & { id: string }) {
  const text = error || success || hint;
  return (
    // Always on the page, so that screen readers announce a message that appears later.
    <div id={messageId(id)} aria-live="polite">
      {text && (
        <p
          className={cn(
            "mt-2 flex gap-1.5 text-label",
            error && "font-medium text-error",
            !error && Boolean(success) && "font-medium text-success",
            !error && !success && "text-muted",
          )}
        >
          {error && (
            <CircleAlert
              size={14}
              aria-hidden="true"
              className="mt-px shrink-0 [&>circle]:fill-current [&>line]:stroke-white [&>line]:stroke-3"
            />
          )}
          {text}
        </p>
      )}
    </div>
  );
}

/** Label above, field in the middle, message below. */
export function Field({
  id,
  label,
  optional,
  variant = "default",
  className,
  children,
  ...message
}: FieldProps & {
  id: string;
  variant?: FieldVariant;
  className?: string;
  children: ReactNode;
}) {
  return (
    <div className={className}>
      <label
        htmlFor={id}
        className={cn(
          "mb-2 block w-fit",
          variant === "dashboard"
            ? "text-body-sm leading-tight font-bold text-ink"
            : "text-label font-medium text-muted",
        )}
      >
        {label}
        {optional && " (optional)"}
      </label>
      {children}
      <FieldMessage id={id} {...message} />
    </div>
  );
}
