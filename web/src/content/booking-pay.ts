import { isConfirmed, settings } from "@elite-cloak-room/config";

/*
 * Text of step 5 (C5 · Review & pay), of the payment states (C9) and of the confirmation (C6). Part
 * of `bookingText` (content/booking.ts, as `bookingText.pay`), so the same rules apply: plain
 * strings only, `{name}` places are filled with `fill`. Nothing here promises what is not built:
 * no WhatsApp or email messages are sent yet, and unconfirmed settings are not stated as facts.
 */

const { min, max } = settings.cancellation.refundWorkingDays;
const refundDays = isConfirmed("cancellation.refundWorkingDays")
  ? ` in ${min}–${max} working days`
  : "";
const taxNote =
  isConfirmed("tax.includedInPrices") && settings.tax.includedInPrices
    ? " · Prices include taxes"
    : "";

export const bookingPayText = {
  // C5 · Step 5
  title: "Review & pay",
  lead: "Check your booking details, then pay securely.",
  detailsTitle: "Your booking details",
  editNote:
    "Changing something in a step releases this price and your held time slot; we work out the price again when you come back here.",
  edit: "Edit",
  editLabel: "Edit {section}",
  rowPlan: "Plan",
  rowItems: "Items",
  rowPickup: "Pick-up",
  rowStorage: "Storage & return",
  rowNote: "Note for our team",
  rowContact: "Contact",
  methodTitle: "Payment method",
  methodLead: "You choose how to pay in Razorpay's secure window after you press Pay.",
  methods: [
    { name: "UPI", hint: "Pay with any UPI app" },
    { name: "Debit / Credit card", hint: "Visa, Mastercard, RuPay" },
    { name: "Net banking", hint: "All major banks" },
  ],
  securedBy: "Payments are processed securely by Razorpay.",
  termsBefore: "I agree to the ",
  termsLink: "Terms of Use",
  termsMiddle: ", ",
  refundLink: "Refund & Cancellation",
  termsAfterRefund: " policy and the ",
  itemsLink: "Items we can't store",
  termsEnd: " list.",
  termsRequired: "Tick the box to agree to the terms before you pay.",
  back: "← Back to storage & return",

  // The card on the right
  priceTitle: "Price details",
  free: "Free",
  total: "Total",
  pay: "Pay {amount}",
  opening: "Opening Razorpay…",
  checkoutNotLoaded:
    "We couldn't open Razorpay's payment window. Check your connection and try again.",
  secureNote: `Secure payment${taxNote}`,
  pricing: "Working out your price…",
  heldFor: "Price and time slot held for {time}",
  heldForLabel: "The price and your time slot are held for {minutes} more minutes.",
  expiredTitle: "This price has expired",
  expiredText: "Prices are held for 30 minutes. Update it to hold your time slot again.",
  updatePrice: "Update price",
  notPricedTitle: "We couldn't work out your price",
  chooseSlot: "Choose another time slot",
  choosePickup: "Choose your pick-up",
  unavailableTitle: "Online payment isn't available yet",
  unavailableText:
    "Your booking and its price are saved. You can pay here as soon as online payment opens.",

  // C9 · Payment states
  stateBadge: "Step 5",
  processingTitle: "Confirming your payment…",
  processingText: "This usually takes a few seconds. Please don't close or refresh this page.",
  processingChip: "{amount} · Booking {reference}",
  processingChipMethod: "{amount} · {method} · Booking {reference}",
  waitingTitle: "We're still waiting for Razorpay",
  waitingText: `If money was taken, your booking is confirmed or refunded${refundDays} by itself. Check again in a few minutes.`,
  checkAgain: "Check again",
  failedTitle: "Payment didn't go through",
  failedText: `No money was taken. If any amount was deducted, it will be refunded automatically${refundDays}.`,
  failedReasons: {
    declined: "Your bank or card declined the payment.",
    authentication: "The payment wasn't approved in your bank's or UPI app's confirmation step.",
    network: "The connection to your bank dropped before the payment finished.",
    other: "Razorpay couldn't complete the payment.",
  },
  tryAgain: "Try again",
  changeMethod: "Change method",
  stillStuck: "Still stuck? Chat with us on WhatsApp",
  cancelledTitle: "Payment cancelled",
  cancelledText: "You closed the payment window before paying. Nothing was charged.",
  close: "Close",
  notPayable:
    "This booking isn't waiting for payment any more. If money was taken, it will be refunded by itself.",

  // C6 · Booking confirmed
  confirmedTitle: "Booking confirmed!",
  confirmedEmoji: "🎉",
  confirmedText: "Keep your Booking ID handy: our team asks for it at pick-up.",
  copy: "Copy Booking ID",
  copied: "Booking ID copied",
  summaryTitle: "Booking summary",
  summaryPickup: "Pick-up",
  summaryAddress: "Address",
  summaryPlan: "Plan",
  summaryStorage: "Storage",
  summaryPaid: "Paid",
  nextTitle: "What happens next",
  next: [
    {
      title: "Keep your things ready",
      text: "Pack small items in your box and bucket before we arrive.",
    },
    {
      title: "Be there at your slot",
      text: "Someone should be at the pick-up address during your time slot.",
    },
    { title: "We pick up on {date}", text: "Between {slot}. Our team checks your items with you." },
  ],
  backHome: "Back to home",
  addToCalendar: "Add to calendar",
  calendarTitle: "Elite Cloak Room pick-up ({reference})",
  methodNames: {
    UPI: "UPI",
    CARD: "Card",
    NETBANKING: "Net banking",
    WALLET: "Wallet",
    EMI: "EMI",
    PAYLATER: "Pay later",
  },
  confirmedPageTitle: "Booking confirmed",
};

export type BookingPayText = typeof bookingPayText;
