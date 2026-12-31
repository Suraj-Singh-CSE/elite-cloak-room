import { useId, type ComponentProps } from "react";
import { CircleCheck } from "lucide-react";
import { cn } from "@/lib/cn";
import { Field, fieldAria, fieldBoxClasses, fieldTextClasses, type FieldProps } from "./field";

export type InputProps = Omit<ComponentProps<"input">, "prefix" | "size" | "type"> &
  FieldProps & {
    /** For passwords use PasswordInput. */
    type?: "text" | "email" | "tel" | "url" | "search" | "number" | "date";
    /** Fixed text before the value, for example "+91". */
    prefix?: string;
  };

/** Text field with its label and message. `className` goes on the outer element. */
export function Input({
  id: idProp,
  label,
  optional,
  hint,
  error,
  success,
  prefix,
  type = "text",
  className,
  "aria-describedby": describedBy,
  ...props
}: InputProps) {
  const generatedId = useId();
  const id = idProp ?? generatedId;
  const prefixId = `${id}-prefix`;
  const message = { hint, error, success };

  return (
    <Field id={id} label={label} optional={optional} className={className} {...message}>
      <div className={cn("flex h-13 items-center", fieldBoxClasses(message))}>
        {prefix && (
          <span
            id={prefixId}
            className="ml-4 shrink-0 border-r border-line pr-2.5 text-body leading-tight font-medium sm:text-body-md sm:leading-tight"
          >
            {prefix}
          </span>
        )}
        <input
          {...props}
          {...fieldAria(id, message, prefix && prefixId, describedBy)}
          id={id}
          type={type}
          className={cn(
            "h-full w-full min-w-0 rounded-md pr-4",
            prefix ? "pl-2.5" : "pl-4",
            fieldTextClasses,
          )}
        />
        {!error && success && (
          <CircleCheck
            size={20}
            aria-hidden="true"
            className="mr-4 shrink-0 text-success [&>circle]:fill-current [&>path]:stroke-white"
          />
        )}
      </div>
    </Field>
  );
}
