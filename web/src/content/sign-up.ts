/*
 * Text of the sign-up screens (D-B1, steps 1 to 3) and of "Welcome" after sign-up (D-B7). Messages
 * for errors of the API are in auth-errors.ts.
 */

export const signUpMetadata = {
  title: "Sign up",
  description: "Create your Elite Cloak Room account to book pick-ups and manage your storage.",
};

export const welcomeMetadata = {
  title: "Welcome",
  description: "Your Elite Cloak Room account is ready.",
};

export const signUpText = {
  progress: (step: number, of: number) => `Step ${step} of ${of}`,
  alreadyHaveAccount: "Already have an account?",
  login: "Login",
  back: "Back",
  /** Alt text of the sign-up screens' illustration. */
  illustration: "A student unlocking their account safely on a phone",

  details: {
    title: "Create your account",
    subtitle: "Book pick-ups, track your items and manage storage in one place.",
    fullName: "Full name",
    mobile: "Mobile number",
    email: "Email",
    submit: "Continue",
    submitting: "Sending code…",
  },

  verify: {
    title: "Verify your phone",
    sentTo: "Enter the 6-digit code sent to",
    change: "Change",
    changeLabel: "Change number",
    code: "6-digit code",
    submit: "Verify",
    submitting: "Verifying…",
    didntGetCode: "Didn't get the code?",
    resendIn: (time: string) => `Resend in ${time}`,
    resend: "Resend code",
    resending: "Sending…",
    resent: "We've sent you a new code.",
  },

  password: {
    title: "Set your password",
    subtitle: "Choose a password you'll use to log in to Elite Cloak Room.",
    password: "Password",
    confirm: "Confirm password",
    rules: {
      length: "At least 8 characters",
      numberAndSymbol: "One number and one symbol",
      notPhone: "Not your mobile number",
    },
    rulesLabel: "Your password needs",
    ruleMet: "done",
    ruleNotMet: "not yet",
    // TODO(Phase 4): show when the sign-up API accepts a referral code. Not rendered until then.
    referral: "Have a referral code?",
    referralCode: "Referral code",
    whatsapp: "Send me booking updates on WhatsApp (pick-up, storage, delivery)",
    termsBefore: "I agree to the",
    terms: "Terms of Use",
    termsAnd: "and",
    privacy: "Privacy Policy",
    newTab: "(opens in a new tab)",
    submit: "Create account",
    submitting: "Creating your account…",
  },

  /** Problems found in the browser, before anything is sent. */
  errors: {
    fullNameMissing: "Enter your full name.",
    fullNameTooLong: "Use at most 100 characters for your name.",
    fullNameLetters: "Enter your name with letters.",
    mobileMissing: "Enter your mobile number.",
    mobileInvalid: "Enter a valid 10-digit mobile number.",
    emailInvalid: "Enter a valid email address.",
    codeIncomplete: "Enter the 6-digit code.",
    passwordMissing: "Choose a password.",
    passwordRules: "Your password doesn't meet the rules below.",
    confirmMissing: "Enter your password again.",
    passwordsDontMatch: "Passwords don't match.",
    terms: "Agree to the Terms of Use and Privacy Policy to continue.",
    retry: "Try again",
  },
} as const;

export const welcomeText = {
  title: (firstName: string) => (firstName ? `Welcome, ${firstName}!` : "Welcome!"),
  text: "Your account is ready. Let's get your things stored safely.",
  continueBooking: "Continue booking",
  continue: "Continue",
  loading: "Getting your account ready…",
};
