/**
 * Joins class names and skips empty ones: cn("a", isOpen && "b").
 *
 * It does not settle conflicts, so use a component's props to change its size or colour, and
 * `className` for what the component does not set itself, such as margins and width.
 */
export function cn(...classes: (string | false | null | undefined)[]): string {
  return classes.filter(Boolean).join(" ");
}
