import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Link } from "@/components/ui/link";
import { PasswordInput } from "@/components/ui/password-input";
import { Textarea } from "@/components/ui/textarea";
import { Example, GroupTitle } from "./parts";

const gridClasses = "grid items-start gap-x-10 gap-y-7 sm:grid-cols-2";

export function Inputs() {
  return (
    <>
      <GroupTitle>Input</GroupTitle>
      <div className={gridClasses}>
        <Example caption="label, with a value">
          <Input label="Full name" defaultValue="Rahul Sharma" />
        </Example>
        <Example caption="placeholder">
          <Input label="Full name" placeholder="e.g. Rahul Sharma" />
        </Example>
        <Example caption="optional hint">
          <Input
            label="Booking ID"
            optional
            placeholder="e.g. ECR-10245"
            hint="You find it in your confirmation email."
          />
        </Example>
        <Example caption="error">
          <Input label="Email" type="email" defaultValue="rahul@" error="Enter a valid email." />
        </Example>
        <Example caption="success">
          <Input
            label="Referral code"
            optional
            defaultValue="RAHUL100"
            success="Code applied! Your referral discount will show at checkout."
          />
        </Example>
        <Example caption="disabled">
          <Input label="College" disabled defaultValue="LPU, Phagwara" />
        </Example>
        <Example caption={'prefix="+91"'}>
          <Input label="Mobile number" type="tel" prefix="+91" defaultValue="98765 43210" />
        </Example>
        <Example caption={'prefix="+91" error'}>
          <Input
            label="Mobile number"
            type="tel"
            prefix="+91"
            defaultValue="98765 4321"
            error="Enter a valid 10-digit mobile number."
          />
        </Example>
      </div>

      <GroupTitle>PasswordInput</GroupTitle>
      <div className={gridClasses}>
        <Example caption={'autoComplete="new-password" hint'}>
          <PasswordInput
            label="New password"
            autoComplete="new-password"
            defaultValue="sample-only"
            hint="At least 8 characters, including 1 number"
          />
        </Example>
        <Example caption={'autoComplete="current-password" error'}>
          <PasswordInput
            label="Password"
            autoComplete="current-password"
            defaultValue="sample-only"
            error="Incorrect password. Try again or reset it."
          />
        </Example>
        <Example caption={'variant="dashboard" success (D17)'}>
          <PasswordInput
            variant="dashboard"
            label="Confirm new password"
            autoComplete="new-password"
            defaultValue="sample-only"
            success="Passwords match"
          />
        </Example>
      </div>

      <GroupTitle>Textarea</GroupTitle>
      <div className={gridClasses}>
        <Example caption="optional placeholder">
          <Textarea
            label="Note for our team"
            optional
            placeholder="e.g. Mattress is double-size, cycle has a lock…"
          />
        </Example>
        <Example caption="rows={5} error">
          <Textarea
            label="Message"
            rows={5}
            placeholder="Tell us how we can help…"
            error="Please write a message."
          />
        </Example>
      </div>
    </>
  );
}

export function Checkboxes() {
  const terms = (
    <>
      I agree to the <Link href="#checkboxes">Terms of Use</Link> and{" "}
      <Link href="#checkboxes">Privacy Policy</Link>
    </>
  );
  return (
    <div className="mt-6 grid items-start gap-x-10 gap-y-7 sm:grid-cols-2">
      <Example caption={'size="sm" (default)'}>
        <Checkbox label="Remember me" />
      </Example>
      <Example caption="defaultChecked">
        <Checkbox
          defaultChecked
          label="Send me booking updates on WhatsApp (pick-up, storage, delivery)"
        />
      </Example>
      <Example caption="label with links">
        <Checkbox label={terms} />
      </Example>
      <Example caption="error">
        <Checkbox label={terms} error="Please accept the terms to continue." />
      </Example>
      <Example caption={'size="md"'}>
        <Checkbox size="md" label={terms} />
      </Example>
      <Example caption={'size="md" defaultChecked'}>
        <Checkbox size="md" defaultChecked label={terms} />
      </Example>
      <Example caption="disabled">
        <Checkbox disabled label="Remember me" />
      </Example>
      <Example caption="disabled defaultChecked">
        <Checkbox disabled defaultChecked label="Remember me" />
      </Example>
    </div>
  );
}
