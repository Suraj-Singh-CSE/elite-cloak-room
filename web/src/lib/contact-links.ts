export type ContactDetail = {
  text: string;
  /** Placeholders are shown as text and never become links. */
  isPlaceholder: boolean;
};

/** The number in international form, or undefined if it is not a real, complete number. */
function phoneNumber({ text, isPlaceholder }: ContactDetail): string | undefined {
  const number = text.replace(/[\s()-]/g, "");
  return !isPlaceholder && /^\+[1-9]\d{7,14}$/.test(number) ? number : undefined;
}

export function phoneLink(phone: ContactDetail): string | undefined {
  const number = phoneNumber(phone);
  return number && `tel:${number}`;
}

export function whatsappLink(whatsapp: ContactDetail): string | undefined {
  const number = phoneNumber(whatsapp);
  return number && `https://wa.me/${number.slice(1)}`;
}

export function emailLink({ text, isPlaceholder }: ContactDetail): string | undefined {
  return isPlaceholder ? undefined : `mailto:${text}`;
}
