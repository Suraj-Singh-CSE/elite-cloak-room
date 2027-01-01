import { cn } from "@/lib/cn";
import type { PasswordCheck } from "@/lib/password-rules";

export type PasswordChecklistProps<Rule extends string = keyof PasswordCheck> = {
  id?: string;
  /**
   * Which rules are met: `checkPassword` in lib/password-rules.ts, or the rules of another screen,
   * such as D17's "Not the same as your old password".
   */
  check: Record<Rule, boolean>;
  /** The text of each line, in the order they are shown. */
  lines: Record<Rule, string>;
  /** Read before the lines by screen readers: "Your password needs". */
  label: string;
  /** Read after a line: "done" and "not yet". */
  metText: string;
  notMetText: string;
  className?: string;
};

/**
 * The password rules as a checklist that follows what is typed, drawn like the one of D17: a green
 * tick for a rule that is met. Give the password field `aria-describedby={id}` so that screen
 * readers read the rules with it. It does not announce every key press.
 */
export function PasswordChecklist<Rule extends string = keyof PasswordCheck>({
  id,
  check,
  lines,
  label,
  metText,
  notMetText,
  className,
}: PasswordChecklistProps<Rule>) {
  const order = Object.keys(lines) as Rule[];
  return (
    <div id={id} className={className}>
      <p className="sr-only">{label}</p>
      <ul className="flex flex-col gap-1.5 text-label leading-tight">
        {order.map((rule) => {
          const met = check[rule];
          return (
            <li key={rule} className="flex items-center gap-2 text-muted">
              <span
                aria-hidden="true"
                className={cn("w-2.75 text-center font-bold", met ? "text-success" : "text-faint")}
              >
                {met ? "✓" : "•"}
              </span>
              {lines[rule]}
              <span className="sr-only">, {met ? metText : notMetText}</span>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
