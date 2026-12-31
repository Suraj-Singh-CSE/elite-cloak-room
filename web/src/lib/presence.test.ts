import { describe, expect, it } from "vitest";
import type { Contact } from "@/config/site";
import { routes } from "@/lib/routes";
import { locationName, locationsByStatus, notifyTarget, type Location } from "./presence";

const lpu: Location = {
  id: "lpu",
  name: "LPU Campus",
  city: "Phagwara",
  state: "Punjab",
  status: "live",
};
const jaipur: Location = {
  id: "jaipur",
  name: "Jaipur",
  city: "Jaipur",
  state: "Rajasthan",
  status: "coming-soon",
};
const amritsar: Location = { ...jaipur, id: "amritsar", name: "Amritsar", status: "live" };

describe("locations", () => {
  it("names a campus with its state", () => {
    expect(locationName(lpu)).toBe("LPU Campus, Punjab");
  });

  it("splits the places by status and keeps their order", () => {
    expect(locationsByStatus([jaipur, lpu, amritsar])).toEqual({
      live: [lpu, amritsar],
      comingSoon: [jaipur],
    });
    expect(locationsByStatus([lpu]).comingSoon).toEqual([]);
  });
});

describe("notifyTarget", () => {
  const unknown = { text: "+91 XXXXX XXXXX", isPlaceholder: true };
  const contact = (whatsapp: Contact["whatsapp"], email: Contact["email"]): Contact => ({
    phone: unknown,
    whatsapp,
    email,
  });

  it("goes to the Support page while no contact detail is confirmed", () => {
    expect(notifyTarget(contact(unknown, { text: "a@b.c", isPlaceholder: true }))).toEqual({
      href: routes.support,
      destination: "support",
    });
  });

  it("opens WhatsApp, or else an email, once confirmed", () => {
    const email = { text: "hello@example.com", isPlaceholder: false };
    expect(notifyTarget(contact({ text: "+91 98765 43210", isPlaceholder: false }, email))).toEqual(
      { href: "https://wa.me/919876543210", destination: "whatsapp" },
    );
    expect(notifyTarget(contact(unknown, email))).toEqual({
      href: "mailto:hello@example.com",
      destination: "email",
    });
  });
});
