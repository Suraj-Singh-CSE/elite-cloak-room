"use client";

import { useId, useRef, useState, type FormEvent, type ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import type { contactForm as contactFormText } from "@/content/support";
import { cn } from "@/lib/cn";
import { TopicSelect } from "./topic-select";
import {
  contactFormLimits,
  emptyContactForm,
  validateContactForm,
  type ContactFormField,
  type ContactFormValues,
  type ContactMessage,
} from "./validate-contact-form";

export type SendResult = { status: "sent" } | { status: "unavailable" } | { status: "failed" };

/** Sends a checked message. The one place to connect the backend when sending arrives. */
export type SendContactMessage = (message: ContactMessage) => Promise<SendResult>;

/** Until Phase 5 there is nowhere to send a message: nothing leaves the browser. */
export const sendingNotAvailable: SendContactMessage = async () => ({ status: "unavailable" });

/** Another way to reach the team, from the settings file. No link while it is a placeholder. */
export type OtherWay = { label: string; text: string; href?: string };

export type ContactFormProps = {
  text: typeof contactFormText;
  /** Shown when the message cannot be sent online. */
  otherWays: readonly OtherWay[];
  /** Default: sendingNotAvailable. */
  send?: SendContactMessage;
};

const fieldOrder: ContactFormField[] = ["name", "phone", "email", "topic", "bookingId", "message"];

function Notice({
  tone,
  title,
  children,
}: {
  tone: "info" | "success" | "error";
  title: string;
  children: ReactNode;
}) {
  return (
    <div
      className={cn(
        "flex flex-col gap-2 rounded-lg p-4 text-body-sm",
        tone === "info" && "bg-lavender-soft text-navy",
        tone === "success" && "bg-success-soft text-success-strong",
        tone === "error" && "bg-error-soft text-error-strong",
      )}
    >
      <p className="font-bold">{title}</p>
      {children}
    </div>
  );
}

function OtherWays({ ways }: { ways: readonly OtherWay[] }) {
  return (
    <ul className="flex flex-col gap-1">
      {ways.map((way) => (
        <li key={way.label}>
          {way.label}:{" "}
          {way.href ? (
            <a
              href={way.href}
              className="rounded-xs font-bold underline underline-offset-4"
              {...(way.href.startsWith("http") && { target: "_blank", rel: "noopener noreferrer" })}
            >
              {way.text}
            </a>
          ) : (
            <span className="font-bold">{way.text}</span>
          )}
        </li>
      ))}
    </ul>
  );
}

/**
 * The "Send us a message" form. It checks the fields in the browser and hands a clean message to
 * `send`. The fields have no `name`, so a submit before JavaScript has loaded puts no personal data
 * in the address or anywhere else.
 */
export function ContactForm({ text, otherWays, send = sendingNotAvailable }: ContactFormProps) {
  const [values, setValues] = useState<ContactFormValues>(emptyContactForm);
  const [errors, setErrors] = useState<Partial<Record<ContactFormField, string>>>({});
  const [result, setResult] = useState<SendResult["status"] | "invalid" | null>(null);
  const [sending, setSending] = useState(false);
  const form = useRef<HTMLFormElement>(null);
  const titleId = useId();
  const { fields } = text;
  const topicIds = text.topics.map((topic) => topic.id);

  function update(field: ContactFormField, value: string) {
    setValues((current) => ({ ...current, [field]: value }));
    // An error goes away as soon as the field is changed; it is checked again on sending.
    if (errors[field]) setErrors((current) => ({ ...current, [field]: undefined }));
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const checked = validateContactForm(values, topicIds);
    if (!checked.ok) {
      setErrors(checked.errors);
      setResult("invalid");
      const first = fieldOrder.find((field) => checked.errors[field]);
      form.current?.querySelector<HTMLElement>(`[data-field="${first}"]`)?.focus();
      return;
    }
    setErrors({});
    setSending(true);
    try {
      const outcome = await send(checked.message);
      setResult(outcome.status);
      if (outcome.status === "sent") setValues(emptyContactForm);
    } catch {
      setResult("failed");
    } finally {
      setSending(false);
    }
  }

  return (
    <form
      ref={form}
      noValidate
      aria-labelledby={titleId}
      onSubmit={handleSubmit}
      className="flex min-w-0 flex-1 flex-col gap-4.5 rounded-3xl bg-white px-5 py-7 shadow-card sm:p-9"
    >
      <h2 id={titleId} className="text-title-lg leading-tight font-bold text-ink">
        {text.title}
      </h2>
      <p className="text-body-md leading-tight text-muted">{text.subtitle}</p>

      <div className="grid gap-4.5 sm:grid-cols-2 sm:gap-4">
        <Input
          data-field="name"
          label={fields.name.label}
          placeholder={fields.name.placeholder}
          autoComplete="name"
          maxLength={contactFormLimits.nameMax}
          value={values.name}
          onChange={(event) => update("name", event.target.value)}
          error={errors.name}
        />
        <Input
          data-field="phone"
          type="tel"
          inputMode="tel"
          prefix="+91"
          label={fields.phone.label}
          placeholder={fields.phone.placeholder}
          autoComplete="tel-national"
          maxLength={16}
          value={values.phone}
          onChange={(event) => update("phone", event.target.value)}
          error={errors.phone}
        />
      </div>
      <div className="grid gap-4.5 sm:grid-cols-2 sm:gap-4">
        <Input
          data-field="email"
          type="email"
          label={fields.email.label}
          placeholder={fields.email.placeholder}
          autoComplete="email"
          maxLength={contactFormLimits.emailMax}
          value={values.email}
          onChange={(event) => update("email", event.target.value)}
          error={errors.email}
        />
        <TopicSelect
          data-field="topic"
          label={fields.topic.label}
          placeholder={fields.topic.placeholder}
          topics={text.topics}
          value={values.topic}
          onChange={(event) => update("topic", event.target.value)}
          error={errors.topic}
        />
      </div>
      <Input
        data-field="bookingId"
        label={fields.bookingId.label}
        optional
        placeholder={fields.bookingId.placeholder}
        autoComplete="off"
        maxLength={contactFormLimits.bookingIdMax}
        value={values.bookingId}
        onChange={(event) => update("bookingId", event.target.value)}
        error={errors.bookingId}
      />
      <Textarea
        data-field="message"
        label={fields.message.label}
        placeholder={fields.message.placeholder}
        rows={5}
        maxLength={contactFormLimits.messageMax}
        value={values.message}
        onChange={(event) => update("message", event.target.value)}
        error={errors.message}
      />

      {/* Always on the page, so that screen readers announce what appears in it. */}
      <div role="status" aria-live="polite" className="empty:hidden">
        {result === "invalid" && (
          <p className="text-body-sm font-medium text-error">{text.errorSummary}</p>
        )}
        {result === "unavailable" && (
          <Notice tone="info" title={text.unavailable.title}>
            <p>{text.unavailable.text}</p>
            <OtherWays ways={otherWays} />
          </Notice>
        )}
        {result === "failed" && (
          <Notice tone="error" title={text.failed.title}>
            <p>{text.failed.text}</p>
            <OtherWays ways={otherWays} />
          </Notice>
        )}
        {result === "sent" && (
          <Notice tone="success" title={text.sent.title}>
            <p>{text.sent.text}</p>
          </Notice>
        )}
      </div>

      <Button
        type="submit"
        size="md"
        loading={sending}
        loadingText={text.sending}
        className="min-w-43.75 self-start"
      >
        {text.submit}
      </Button>
    </form>
  );
}
