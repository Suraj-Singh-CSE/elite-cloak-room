"use client";

import { useState } from "react";
import { PasswordChecklist } from "@/components/auth/password-checklist";
import { StepProgress } from "@/components/auth/step-progress";
import { Banner } from "@/components/ui/banner";
import { OtpInput } from "@/components/ui/otp-input";
import { signUpText } from "@/content/sign-up";
import { checkPassword } from "@/lib/password-rules";
import { Example, GroupTitle } from "./parts";

const gridClasses = "grid items-start gap-x-10 gap-y-7 sm:grid-cols-2";
const { rules } = signUpText.password;

function Code({ initial = "", error }: { initial?: string; error?: string }) {
  const [value, setValue] = useState(initial);
  return <OtpInput label="6-digit code" value={value} onChange={setValue} error={error} />;
}

/** The parts of the sign-up and login screens (D-B1, D-B5). */
export function AccountParts() {
  return (
    <>
      <GroupTitle>OtpInput</GroupTitle>
      <div className={gridClasses}>
        <Example caption="partly filled (click to focus)">
          <Code initial="4827" />
        </Example>
        <Example caption="error">
          <Code initial="482719" error="That code didn't work. Check it or request a new one." />
        </Example>
      </div>

      <GroupTitle>Banner</GroupTitle>
      <div className={gridClasses}>
        <Example caption={'tone="error" (default)'}>
          <Banner>Too many attempts. For your security, please try again in 10 minutes.</Banner>
        </Example>
        <Example caption={'tone="info"'}>
          <Banner tone="info">We&apos;ve sent you a new code.</Banner>
        </Example>
        <Example caption={'tone="success"'}>
          <Banner tone="success">Your password has been changed.</Banner>
        </Example>
      </div>

      <GroupTitle>PasswordChecklist and StepProgress</GroupTitle>
      <div className={gridClasses}>
        <Example caption="nothing met">
          <PasswordChecklist
            check={checkPassword("")}
            lines={rules}
            label="Your password needs"
            metText="done"
            notMetText="not yet"
          />
        </Example>
        <Example caption="all met">
          <PasswordChecklist
            check={checkPassword("Safe-pass1", "9876543210")}
            lines={rules}
            label="Your password needs"
            metText="done"
            notMetText="not yet"
          />
        </Example>
        <Example caption="step 2 of 3">
          <StepProgress step={2} of={3} label="Step 2 of 3" />
        </Example>
      </div>
    </>
  );
}
