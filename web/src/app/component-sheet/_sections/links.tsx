import { Link } from "@/components/ui/link";
import { Example } from "./parts";

export function Links() {
  return (
    <div className="mt-6 flex flex-wrap items-center gap-x-8 gap-y-5 text-body-sm">
      <Example caption={'variant="accent" (default)'}>
        <Link href="#links">See Pricing →</Link>
      </Example>
      <Example caption={'variant="muted"'}>
        <Link href="#links" variant="muted">
          ← Back
        </Link>
      </Example>
      <Example caption={'href="https://…" (opens a new tab)'}>
        <Link href="https://example.com">Another website</Link>
      </Example>
      <Example caption="inside 16px text">
        <p className="text-body">
          New here? <Link href="#links">Create an account</Link>
        </p>
      </Example>
      <Example onNavy caption={'variant="on-navy"'} className="rounded-xl bg-navy px-6 py-4">
        <Link href="#links" variant="on-navy">
          View booking details →
        </Link>
      </Example>
    </div>
  );
}
