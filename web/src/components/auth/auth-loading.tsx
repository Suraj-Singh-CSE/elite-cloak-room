import { Spinner } from "@/components/ui/spinner";
import { cn } from "@/lib/cn";

/**
 * "Checking your login…": the loading state of D-B5 (6), a white box with a spinner and a short
 * text, shown while a page that needs a login waits for the auth state.
 */
export function AuthLoading({
  label = "Checking your login…",
  className,
}: {
  label?: string;
  className?: string;
}) {
  return (
    <div className={cn("flex flex-1 items-center justify-center px-gutter py-20", className)}>
      <p
        role="status"
        aria-live="polite"
        className="flex min-h-13 w-full max-w-150 items-center justify-center gap-2.5 rounded-md border border-line bg-white px-6 text-body-md leading-tight font-bold text-muted"
      >
        <Spinner className="text-navy" />
        {label}
      </p>
    </div>
  );
}
