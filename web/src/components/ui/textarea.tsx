import { useId, type ComponentProps } from "react";
import { cn } from "@/lib/cn";
import { Field, fieldAria, fieldBoxClasses, fieldTextClasses, type FieldProps } from "./field";

export type TextareaProps = ComponentProps<"textarea"> & FieldProps;

/** Multi-line text field. Set its height with `rows`; it is never lower than 90px. */
export function Textarea({
  id: idProp,
  label,
  optional,
  hint,
  error,
  success,
  className,
  "aria-describedby": describedBy,
  ...props
}: TextareaProps) {
  const generatedId = useId();
  const id = idProp ?? generatedId;
  const message = { hint, error, success };

  return (
    <Field id={id} label={label} optional={optional} className={className} {...message}>
      <div className={cn("flex", fieldBoxClasses(message))}>
        <textarea
          {...props}
          {...fieldAria(id, message, describedBy)}
          id={id}
          className={cn("min-h-22 w-full resize-y rounded-md px-4 py-3.25", fieldTextClasses)}
        />
      </div>
    </Field>
  );
}
