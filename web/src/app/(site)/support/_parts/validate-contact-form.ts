/*
 * Checks the contact form in the browser, so that a student sees mistakes at once. The backend
 * will check everything again when sending arrives (Phase 5): this is not a security check.
 */

export const contactFormLimits = {
  nameMin: 2,
  nameMax: 80,
  emailMax: 254,
  bookingIdMax: 20,
  messageMin: 10,
  messageMax: 1000,
} as const;

export type ContactFormValues = {
  name: string;
  phone: string;
  email: string;
  topic: string;
  bookingId: string;
  message: string;
};

export type ContactFormField = keyof ContactFormValues;

/** The values after checking: trimmed, the number as 10 digits, the booking ID in capitals. */
export type ContactMessage = {
  name: string;
  /** 10 digits, without +91. */
  phone: string;
  email: string;
  topic: string;
  /** Left out when the student did not give one. */
  bookingId?: string;
  message: string;
};

export type ContactFormResult =
  | { ok: true; message: ContactMessage }
  | { ok: false; errors: Partial<Record<ContactFormField, string>> };

export const emptyContactForm: ContactFormValues = {
  name: "",
  phone: "",
  email: "",
  topic: "",
  bookingId: "",
  message: "",
};

/**
 * An Indian mobile number as 10 digits, or undefined. Spaces, dashes, brackets and a leading +91,
 * 91 or 0 are allowed. Mobile numbers start with 6, 7, 8 or 9.
 */
export function normaliseIndianMobile(value: string): string | undefined {
  const digits = value.replace(/[\s()-]/g, "").replace(/^(\+91|91(?=\d{10}$)|0(?=\d{10}$))/, "");
  return /^[6-9]\d{9}$/.test(digits) ? digits : undefined;
}

const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const bookingIdPattern = /^[A-Za-z0-9-]+$/;
const { nameMin, nameMax, emailMax, bookingIdMax, messageMin, messageMax } = contactFormLimits;

/** Checks every field. `topics` are the ids a student can choose. */
export function validateContactForm(
  values: ContactFormValues,
  topics: readonly string[],
): ContactFormResult {
  const errors: Partial<Record<ContactFormField, string>> = {};
  const name = values.name.trim().replace(/\s+/g, " ");
  const email = values.email.trim();
  const bookingId = values.bookingId.trim().toUpperCase();
  const message = values.message.trim();
  const phone = normaliseIndianMobile(values.phone);

  if (!name) errors.name = "Enter your full name.";
  else if (name.length < nameMin) errors.name = `Use at least ${nameMin} characters.`;
  else if (name.length > nameMax) errors.name = `Use ${nameMax} characters or fewer.`;

  if (!values.phone.trim()) errors.phone = "Enter your mobile number.";
  else if (!phone) errors.phone = "Enter a 10-digit Indian mobile number, such as 98765 43210.";

  if (!email) errors.email = "Enter your email address.";
  else if (email.length > emailMax || !emailPattern.test(email)) {
    errors.email = "Enter an email address such as name@example.com.";
  }

  if (!topics.includes(values.topic)) errors.topic = "Choose a topic.";

  if (bookingId.length > bookingIdMax) {
    errors.bookingId = `Use ${bookingIdMax} characters or fewer.`;
  } else if (bookingId && !bookingIdPattern.test(bookingId)) {
    errors.bookingId = "Use only letters, numbers and dashes, such as ECR-10245.";
  }

  if (!message) errors.message = "Tell us how we can help.";
  else if (message.length < messageMin) errors.message = `Write at least ${messageMin} characters.`;
  else if (message.length > messageMax) errors.message = `Use ${messageMax} characters or fewer.`;

  if (Object.keys(errors).length > 0 || !phone) return { ok: false, errors };
  return {
    ok: true,
    message: {
      name,
      phone,
      email,
      topic: values.topic,
      ...(bookingId && { bookingId }),
      message,
    },
  };
}
