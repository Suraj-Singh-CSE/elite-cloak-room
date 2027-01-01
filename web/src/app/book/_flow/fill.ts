/**
 * Fills the `{name}` places of a text from src/content/booking.ts: fill("Step {step} of {total}",
 * { step: 2, total: 5 }) is "Step 2 of 5". A place without a value stays as it is.
 */
export function fill(template: string, values: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (place, name: string) =>
    name in values ? String(values[name]) : place,
  );
}
