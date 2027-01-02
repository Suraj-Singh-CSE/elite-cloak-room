/*
 * Text of the login screens (D-B2), "Forgot password" (D-B4), the change-password popup (D17) and
 * the log-out popup (D18). Messages for errors of the API are in auth-errors.ts.
 */

export const loginMetadata = {
  title: "Login",
  description: "Log in to Elite Cloak Room to book pick-ups and manage your stored items.",
};

export const forgotPasswordMetadata = {
  title: "Forgot password",
  description:
    "Reset the password of your Elite Cloak Room account with a code sent to your phone.",
};

export const accountPasswordMetadata = {
  title: "Change password",
  description: "Change the password you use to log in to Elite Cloak Room.",
};

export const loginText = {
  /** Alt text of the login and forgot-password screens' illustration. */
  illustration: "A student riding a bicycle with a parcel on the back",
  title: "Welcome back",
  subtitle: "Login to manage your bookings.",
  subtitleBooking: "Login to continue booking.",
  /** D-B2 "from Book Now": the plan is not known yet, so it is not named (Phase 3). */
  bookingBanner: "Login or sign up to continue your booking.",
  tabsLabel: "How to log in",
  passwordTab: "Password",
  otpTab: "OTP",
  identifier: "Email or mobile number",
  password: "Password",
  forgotPassword: "Forgot password?",
  submit: "Login",
  submitting: "Logging you in…",
  newHere: "New here?",
  createAccount: "Create an account",
  useCode: "Log in with a code",

  otp: {
    mobile: "Mobile number",
    hint: "We'll send a 6-digit code to this number.",
    submit: "Send OTP",
    submitting: "Sending code…",
  },

  verify: {
    title: "Enter the code",
    sentTo: "Enter the 6-digit code sent to",
    change: "Change",
    changeLabel: "Change number",
    code: "6-digit code",
    submit: "Login",
    submitting: "Logging you in…",
    didntGetCode: "Didn't get the code?",
    resendIn: (time: string) => `Resend in ${time}`,
    resend: "Resend code",
    resending: "Sending…",
    resent: "We've sent you a new code.",
    back: "Back",
  },

  /** Problems found in the browser, before anything is sent. */
  errors: {
    identifierMissing: "Enter your mobile number or email.",
    passwordMissing: "Enter your password.",
    mobileMissing: "Enter your mobile number.",
    mobileInvalid: "Enter a valid 10-digit mobile number.",
    codeIncomplete: "Enter the 6-digit code.",
    retry: "Try again",
  },
} as const;

export const forgotPasswordText = {
  back: "Back",
  backToLogin: "Back to login",

  request: {
    title: "Forgot password?",
    subtitle:
      "Enter your registered mobile number or email. We'll send you a 6-digit code to reset your password.",
    identifier: "Mobile number or email",
    submit: "Send code",
    submitting: "Sending code…",
  },

  verify: {
    title: "Enter the code",
    /** Never says that the number has an account: the API answers the same for every number. */
    sentToPhone: (phone: string) =>
      `If ${phone} belongs to an account, we've sent a 6-digit code to it.`,
    sentToEmail:
      "If this email belongs to an account, we've sent a 6-digit code to its mobile number.",
    code: "6-digit code",
    submit: "Verify",
    submitting: "Verifying…",
    didntGetCode: "Didn't get the code?",
    resendIn: (time: string) => `Resend in ${time}`,
    resend: "Resend code",
    resending: "Sending…",
    resent: "If the account exists, we've sent a new code.",
  },

  reset: {
    title: "Create a new password",
    subtitle: "Choose a new password for your account.",
    password: "New password",
    confirm: "Confirm new password",
    rules: {
      length: "At least 8 characters",
      numberAndSymbol: "One number and one symbol",
      notPhone: "Not your mobile number",
    },
    rulesLabel: "Your password needs",
    ruleMet: "done",
    ruleNotMet: "not yet",
    submit: "Save password",
    submitting: "Saving…",
    expired: "Your reset has expired. Ask for a new code to try again.",
  },

  done: {
    title: "Password updated",
    text: "Your password has been changed. You can now log in with your new password.",
    login: "Go to login",
  },

  errors: {
    identifierMissing: "Enter your mobile number or email.",
    identifierInvalid: "Enter a valid mobile number or email address.",
    codeIncomplete: "Enter the 6-digit code.",
    passwordMissing: "Choose a password.",
    passwordRules: "Your password doesn't meet the rules below.",
    confirmMissing: "Enter your password again.",
    passwordsDontMatch: "Passwords don't match.",
    retry: "Try again",
  },
} as const;

export const changePasswordText = {
  title: "Change password",
  subtitle: "For your Elite Cloak Room login",
  close: "Close",
  current: "Current password",
  forgotCurrent: "Forgot your current password? Reset with phone OTP →",
  password: "New password",
  confirm: "Confirm new password",
  passwordsMatch: "Passwords match",
  strength: {
    label: "Password strength",
    weak: "Weak",
    fair: "Fair",
    strong: "Strong",
    veryStrong: "Very strong",
  },
  rules: {
    length: "At least 8 characters",
    numberAndSymbol: "One number and one symbol",
    notOld: "Not the same as your old password",
  },
  rulesLabel: "Your new password needs",
  ruleMet: "done",
  ruleNotMet: "not yet",
  /** TODO(Phase 5): add "and we'll send you a WhatsApp + email alert" once the alerts are sent. */
  safetyNote: "You'll stay logged in here. For your safety, all other devices will be logged out.",
  cancel: "Cancel",
  submit: "Update password",
  submitting: "Updating…",
  setPassword: "Set one with phone OTP",
  updated: "Password updated. Other devices were logged out.",

  errors: {
    currentMissing: "Enter your current password.",
    passwordMissing: "Choose a new password.",
    passwordRules: "Your new password doesn't meet the rules below.",
    sameAsCurrent: "Choose a password different from your current one.",
    confirmMissing: "Enter your new password again.",
    passwordsDontMatch: "Passwords don't match.",
    retry: "Try again",
  },
} as const;

/** The temporary page that opens D17 until the profile page exists (Phase 4). */
export const accountPasswordText = {
  title: "Login & security",
  passwordRow: "Password",
  passwordHint: "Change the password you use to log in.",
  change: "Change",
  loading: "Checking your login…",
};

export const logoutText = {
  title: "Log out of Elite Cloak Room?",
  text: "Your bookings and stored items stay safe. You can log back in anytime with your phone OTP or password.",
  allDevices: "Log out from all devices",
  allDevicesHint: "Use this if you signed in on a friend's phone",
  stay: "Stay logged in",
  logout: "Log out",
  loggingOut: "Logging out…",
  close: "Close",
};
