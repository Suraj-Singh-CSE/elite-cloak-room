import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, test, vi } from "vitest";
import { contactForm } from "@/content/support";
import { ContactForm, type OtherWay } from "./contact-form";

const otherWays: OtherWay[] = [
  { label: "WhatsApp", text: "+91 XXXXX XXXXX" },
  { label: "Email", text: "help@example.com", href: "mailto:help@example.com" },
];

afterEach(() => {
  vi.unstubAllGlobals();
});

async function fillIn(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText("Full name"), "Asha Verma");
  await user.type(screen.getByLabelText("Mobile number"), "98765 43210");
  await user.type(screen.getByLabelText("Email"), "asha@example.com");
  await user.selectOptions(screen.getByLabelText("Topic"), "pick-up");
  await user.type(screen.getByLabelText("Message"), "When will you pick up my things?");
}

test("every field has a label, and the booking ID is marked optional", () => {
  render(<ContactForm text={contactForm} otherWays={otherWays} />);
  for (const label of ["Full name", "Mobile number", "Email", "Topic", "Message"]) {
    expect(screen.getByLabelText(label)).toBeInTheDocument();
  }
  expect(screen.getByLabelText("Booking ID (optional)")).toBeInTheDocument();
});

test("an empty form shows the errors and moves focus to the first field", async () => {
  const user = userEvent.setup();
  render(<ContactForm text={contactForm} otherWays={otherWays} />);
  await user.click(screen.getByRole("button", { name: "Send message" }));
  expect(screen.getByLabelText("Full name")).toHaveFocus();
  expect(screen.getByLabelText("Full name")).toHaveAttribute("aria-invalid", "true");
  expect(screen.getByText("Enter your mobile number.")).toBeInTheDocument();
  expect(screen.getByText(contactForm.errorSummary)).toBeInTheDocument();
});

test("a correct form is not sent anywhere: it says so and shows the other ways", async () => {
  const fetchSpy = vi.fn();
  vi.stubGlobal("fetch", fetchSpy);
  const user = userEvent.setup();
  render(<ContactForm text={contactForm} otherWays={otherWays} />);
  await fillIn(user);
  await user.click(screen.getByRole("button", { name: "Send message" }));

  expect(await screen.findByText(contactForm.unavailable.title)).toBeInTheDocument();
  expect(screen.queryByText(contactForm.sent.title)).not.toBeInTheDocument();
  expect(fetchSpy).not.toHaveBeenCalled();
  // A placeholder detail is text, a confirmed one a link.
  expect(screen.getByText("+91 XXXXX XXXXX").closest("a")).toBeNull();
  expect(screen.getByRole("link", { name: "help@example.com" })).toHaveAttribute(
    "href",
    "mailto:help@example.com",
  );
  // What the student wrote is kept, so it can be copied into another message.
  expect(screen.getByLabelText("Full name")).toHaveValue("Asha Verma");
});

test("the fields have no name, so a plain form submit carries no personal data", () => {
  const { container } = render(<ContactForm text={contactForm} otherWays={otherWays} />);
  expect(container.querySelectorAll("[name]")).toHaveLength(0);
  expect(container.querySelector("form")).not.toHaveAttribute("action");
});

test("a sender given later receives the checked message", async () => {
  const send = vi.fn().mockResolvedValue({ status: "sent" });
  const user = userEvent.setup();
  render(<ContactForm text={contactForm} otherWays={otherWays} send={send} />);
  await fillIn(user);
  await user.click(screen.getByRole("button", { name: "Send message" }));

  expect(await screen.findByText(contactForm.sent.title)).toBeInTheDocument();
  expect(send).toHaveBeenCalledWith({
    name: "Asha Verma",
    phone: "9876543210",
    email: "asha@example.com",
    topic: "pick-up",
    message: "When will you pick up my things?",
  });
});

test("a failed send says so", async () => {
  const send = vi.fn().mockRejectedValue(new Error("offline"));
  const user = userEvent.setup();
  render(<ContactForm text={contactForm} otherWays={otherWays} send={send} />);
  await fillIn(user);
  await user.click(screen.getByRole("button", { name: "Send message" }));
  expect(await screen.findByText(contactForm.failed.title)).toBeInTheDocument();
});
