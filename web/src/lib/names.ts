const nameParts = (name: string) => name.trim().split(/\s+/).filter(Boolean);

/* Splits by what a reader sees as one letter, which can be several characters, as in Hindi. */
const letters = new Intl.Segmenter(undefined, { granularity: "grapheme" });

function firstLetter(word: string): string {
  const [first] = letters.segment(word);
  return first?.segment.toUpperCase() ?? "";
}

/** "Rahul Sharma" gives "Rahul". */
export function firstName(name: string): string {
  return nameParts(name)[0] ?? "";
}

/** "Rahul Kumar Sharma" gives "RS"; a single name gives one letter. */
export function initials(name: string): string {
  const parts = nameParts(name);
  const first = parts[0];
  const last = parts.length > 1 ? parts.at(-1) : undefined;
  return [first, last].map((part) => (part ? firstLetter(part) : "")).join("");
}
