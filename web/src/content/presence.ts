/*
 * Text of the "Our Presence" section, shown on the home page and on About Us. The campuses come
 * from settings.locations.
 */

export const presenceText = {
  title: { bold: "Our", rest: "Presence" },
  heading: { first: "Starting at LPU.", second: "Coming to your city next." },
  text: "We pick up from your hostel, store your things safely, and drop them back when you return.",
  liveDescription: "Pick-up & drop-off across campus",
  comingSoon: "Coming soon",
  liveLegend: "Live",
  mapAlt:
    "Map of India made of small hexagons. A coral marker shows our live campus in Punjab; lavender marks show places we plan to reach.",
  notify: {
    question: "Not in your city yet? Get notified when we launch.",
    /** Plain text beside the button. There is no sign-up form yet, so it must not look like one. */
    statement: "Message us your city and we'll tell you when we launch there.",
    action: "Notify me",
    /** Accessible name of the button, by where it goes. */
    actionLabel: {
      whatsapp: "Notify me — opens WhatsApp",
      email: "Notify me — opens an email to us",
      support: "Notify me — opens our support page",
    },
  },
};
