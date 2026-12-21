import { useId, type ComponentProps, type ReactNode } from "react";
import { Check } from "lucide-react";
import { cn } from "@/lib/cn";
import { fieldAria, FieldMessage } from "./field";

export type CheckboxProps = Omit<ComponentProps<"input">, "size" | "type" | "children"> & {
  /** May contain links, for example to the terms. */
  label: ReactNode;
  /** sm (default) is for account forms, md for the booking flow. */
  size?: "sm" | "md";
  error?: string;
};

/** `className` goes on the outer element. */
export function Checkbox({
  id: idProp,
  label,
  size = "sm",
  error,
  className,
  "aria-describedby": describedBy,
  ...props
}: CheckboxProps) {
  const generatedId = useId();
  const id = idProp ?? generatedId;

  return (
    <div className={className}>
      <div className="flex items-start">
        <span className={cn("relative flex shrink-0", size === "sm" ? "size-5" : "size-5.5")}>
          <input
            {...props}
            {...fieldAria(id, { error }, describedBy)}
            id={id}
            type="checkbox"
            className={cn(
              "peer size-full cursor-pointer appearance-none rounded-xs border bg-white inset-ring-[0.5px] checked:border-navy checked:bg-navy checked:inset-ring-navy disabled:cursor-not-allowed disabled:opacity-50",
              error ? "border-error inset-ring-error" : "border-line inset-ring-line",
            )}
          />
          <Check
            aria-hidden="true"
            strokeWidth={3.5}
            className="pointer-events-none absolute inset-0 m-auto hidden size-3.75 text-white peer-checked:block"
          />
        </span>
        {/* The extra padding makes the label a 44px touch target without moving anything. */}
        <label
          htmlFor={id}
          className={cn(
            "-mb-3 cursor-pointer py-3 text-body-sm text-muted",
            size === "sm" ? "-mt-3 pl-2.5" : "-mt-2.75 pl-3 font-medium",
          )}
        >
          {label}
        </label>
      </div>
      <FieldMessage id={id} error={error} />
    </div>
  );
}
