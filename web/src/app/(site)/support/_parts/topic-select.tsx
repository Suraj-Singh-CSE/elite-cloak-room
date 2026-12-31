import { useId, type ComponentProps } from "react";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";
import {
  Field,
  fieldAria,
  fieldBoxClasses,
  fieldTextClasses,
  type FieldProps,
} from "@/components/ui/field";
import type { ContactTopic } from "@/content/support";

type TopicSelectProps = Omit<ComponentProps<"select">, "children"> &
  Pick<FieldProps, "label" | "error"> & {
    topics: readonly ContactTopic[];
    /** The first, empty choice. */
    placeholder: string;
  };

/** A native list of topics, drawn like the text fields. `className` goes on the outer element. */
export function TopicSelect({
  id: idProp,
  label,
  error,
  topics,
  placeholder,
  className,
  value,
  ...props
}: TopicSelectProps) {
  const generatedId = useId();
  const id = idProp ?? generatedId;

  return (
    <Field id={id} label={label} error={error} className={className}>
      <div className={cn("relative flex h-13 items-center", fieldBoxClasses({ error }))}>
        <select
          {...props}
          {...fieldAria(id, { error })}
          id={id}
          value={value}
          className={cn(
            "h-full w-full min-w-0 cursor-pointer appearance-none rounded-md bg-transparent pr-11 pl-4",
            fieldTextClasses,
          )}
        >
          <option value="">{placeholder}</option>
          {topics.map((topic) => (
            <option key={topic.id} value={topic.id}>
              {topic.label}
            </option>
          ))}
        </select>
        <Icon
          name="chevron-down"
          size={18}
          className="pointer-events-none absolute right-4 text-navy"
        />
      </div>
    </Field>
  );
}
