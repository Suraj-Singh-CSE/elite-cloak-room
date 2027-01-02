// Written by `npm run types:config` from settings.schema.json. Do not edit by hand.

/** Prices, rules, contact details and feature switches of Elite Cloak Room. Everything in this file is public. */
export type Settings = {
  /** Gives code editors hints and spell checking for this file. Do not change it. */
  "$schema": "./settings.schema.json";
  /** The business itself. */
  business: {
    /** Name in page titles and in the copyright line. The lettering of the logo is part of the design and does not change with it. */
    name: string;
    /** Every amount is in Indian rupees. */
    currency: "INR";
    /** Every time and every count of days uses Indian time. */
    timeZone: "Asia/Kolkata";
  };
  /** How students reach the team. null means not known yet. */
  contact: {
    /** Number to call, with country code and spaces. */
    phone: string | null;
    /** WhatsApp number, with country code and spaces. */
    whatsapp: string | null;
    /** Support email address. */
    email: string;
    /** Address of the warehouse or office, on one line. */
    address: string | null;
    /** Full addresses of the social media pages. null is fine: the icon is then shown without a link. */
    socialProfiles: {
      /** Facebook page. */
      facebook: string | null;
      /** X (Twitter) profile. */
      x: string | null;
      /** Instagram profile. */
      instagram: string | null;
    };
  };
  /** When the support team works. */
  support: {
    /** Opening hours. A day that is not listed is closed. */
    hours: Array<{
      /** Short name used by the software. */
      id: string;
      /** The days with these hours. */
      days: Array<"mon" | "tue" | "wed" | "thu" | "fri" | "sat" | "sun">;
      /** Opening time. */
      opens: string;
      /** Closing time. */
      closes: string;
    }>;
    /** Longest wait for a reply, in hours. */
    replyWithinHours: number;
  };
  /** Places where the service runs. Add a campus or city by adding an entry. */
  locations: Array<{
    /** Short name used by the software. Do not change it after bookings exist. */
    id: string;
    /** Name shown to students. */
    name: string;
    /** City. */
    city: string;
    /** State. */
    state: string;
    /** live takes bookings. coming-soon is shown but cannot be booked. */
    status: "live" | "coming-soon";
  }>;
  /** Price of one item, by size. Used by the Custom plan and for extra items on a Basic or Group plan. */
  itemPrices: {
    /** Price of one standard item. In paise: write 55900 for ₹559. */
    standardPaise: number;
    /** Price of one bulky item, such as a cooler or cycle. In paise: write 55900 for ₹559. */
    bulkyPaise: number;
  };
  /** Things that can be stored. */
  items: Array<{
    /** Short name used by the software. Do not change it after bookings exist. */
    id: string;
    /** Name shown to students. */
    name: string;
    /** Decides the price: see itemPrices. */
    size: "standard" | "bulky";
    /** true if it can be added as an extra to a Basic or Group plan. */
    canBeAddOn: boolean;
  }>;
  /** The three plans. All of them include the days in storage.includedDays. */
  plans: {
    /** One student, one fixed set of items. */
    basic: {
      /** Name shown to students. */
      name: string;
      /** Price of the plan. In paise: write 55900 for ₹559. */
      pricePaise: number;
      /** The items in the plan. The Group plan uses the same list for each person. */
      includes: Array<{
        /** The id of an entry in the items list. */
        item: string;
        /** How many the student may store, at most. */
        quantity: number;
      }>;
    };
    /** Roommates who share one pick-up. Each person gets the items of the Basic plan and pays their own share. */
    group: {
      /** Name shown to students. */
      name: string;
      /** Price for each person. In paise: write 55900 for ₹559. */
      pricePerPersonPaise: number;
      /** Smallest group. */
      minPeople: number;
      /** Largest group. */
      maxPeople: number;
      /** How long a group booking waits for the roommates to join and pay, in hours. */
      holdHours: number;
    };
    /** The student chooses items and pays for each one: see itemPrices. */
    custom: {
      /** Name shown to students. */
      name: string;
    };
  };
  /** Extra service: the team packs and seals the items. */
  packing: {
    /** Price of the service. In paise: write 55900 for ₹559. */
    pricePaise: number;
  };
  /** How long items are stored. */
  storage: {
    /** Days of storage in every plan. */
    includedDays: number;
    /** Price of one extra week. In paise: write 55900 for ₹559. */
    extraWeekPaise: number;
    /** The most extra weeks a student can add. */
    maxExtraWeeks: number;
    /** The reminder is sent this many days before the storage ends. */
    reminderDaysBeforeEnd: number;
  };
  /** Pick-up and drop-off at the student's hostel. The same rules apply to both. */
  visits: {
    /** The times a student can choose. They must not overlap. */
    timeSlots: Array<{
      /** Short name used by the software. Do not change it after bookings exist. */
      id: string;
      /** Start time. */
      start: string;
      /** End time. */
      end: string;
    }>;
    /** A visit booked at least this many days ahead is free. */
    freeFromDaysAhead: number;
    /** Price of a visit booked after the free limit but not for the same day. With a limit of 2 days, that is exactly 1 day ahead. 0 means free. In paise: write 55900 for ₹559. */
    shortNoticePaise: number | null;
    /** Price of a visit booked for the same day. In paise: write 55900 for ₹559. */
    sameDayPaise: number;
    /** A slot can be changed free of charge until this many hours before it starts. */
    freeRescheduleHours: number;
    /** How many pick-ups, and separately how many returns, the team can do in one time slot on one day. A slot is full when this many are booked. */
    slotCapacity: number;
  };
  /** Ways to pay less. */
  discounts: {
    /** Discount for booking early. */
    earlyBird: {
      /** Discount in percent. Write 10 for 10%. */
      percent: number;
      /** The booking must be made at least this many days ahead. */
      fromDaysAhead: number;
    };
    /** Reward for inviting a friend. */
    referral: {
      /** Taken off the friend's first booking. In paise: write 55900 for ₹559. */
      friendDiscountPaise: number;
      /** Credit for the student who shared the code, given when the friend's pick-up is done. In paise: write 55900 for ₹559. */
      referrerCreditPaise: number;
    };
  };
  /** Cancelling a booking and getting money back. */
  cancellation: {
    /** Cancelling at least this many days before the pick-up gives a full refund. */
    fullRefundDaysBefore: number | null;
    /** Fee for cancelling later than that, but before the pick-up day. 0 means no fee. In paise: write 55900 for ₹559. */
    lateFeePaise: number | null;
    /** Fee for cancelling on the pick-up day. 0 means no fee. In paise: write 55900 for ₹559. */
    pickUpDayFeePaise: number | null;
    /** false: the price of the plan is not refunded once the items are picked up. */
    planRefundableAfterPickUp: boolean;
    /** How long a refund takes to arrive, in working days. */
    refundWorkingDays: {
      /** Shortest time. */
      min: number;
      /** Longest time. */
      max: number;
    };
  };
  /** Tax on the prices. */
  tax: {
    /** true: the prices in this file already include taxes. */
    includedInPrices: boolean;
  };
  /** Compensation for lost or damaged items. */
  damageCover: {
    /** The highest compensation. In paise: write 55900 for ₹559. */
    maxPaise: number | null;
  };
  /** Switches: true shows the feature, false hides it. Switch one on only when it is built and the values it needs are confirmed. */
  features: {
    /** The Group plan, with invitations for roommates. */
    groupBooking: boolean;
    /** The Custom plan, where the student pays for each item. */
    customPlan: boolean;
    /** The packing service as an add-on. */
    packing: boolean;
    /** Pick-up or drop-off on the same day. */
    sameDay: boolean;
    /** The discount for booking early. */
    earlyBird: boolean;
    /** Referral codes, the discount and the Refer & earn page. */
    referral: boolean;
    /** Paying online with Razorpay. */
    onlinePayment: boolean;
    /** The Continue with Google button for login and sign-up. */
    googleLogin: boolean;
  };
  /** Values the client has not confirmed yet. Remove an entry when its value is confirmed. */
  unconfirmed: Array<{
    /** Where the value is, with dots between the names, such as contact.phone. A whole group, such as plans.basic, covers everything in it. For an entry in a list, use its id: locations.lpu. */
    path: string;
    /** What to ask the client. */
    question: string;
  }>;
};
