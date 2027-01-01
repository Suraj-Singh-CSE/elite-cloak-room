-- Bookings, saved addresses, visits (pick-up and return), time-slot counters, payments and the
-- Razorpay webhook log (part 3.0). Written for PostgreSQL 16 and newer.
-- Never change this file once it is on develop: add a new V<n>__... file instead.
-- All times are timestamptz, stored in UTC; a visit date is a date in Asia/Kolkata. Money is in
-- whole paise (bigint). Ids of items, time slots and locations are the ids of settings.json; the
-- database checks only their format, the API checks that they exist.
-- Only the Basic plan is built in Phase 3. The lists below already allow GROUP and CUSTOM, so
-- Phase 3b only adds columns or tables and never changes a row that exists.

-- ---------------------------------------------------------------------------------------------
-- addresses
-- ---------------------------------------------------------------------------------------------

CREATE TABLE addresses (
    id          uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version     bigint      NOT NULL DEFAULT 0,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind        text        NOT NULL,
    label       text,
    location_id text        NOT NULL,
    hostel      text,
    room        text,
    house       text,
    street      text,
    landmark    text,
    city        text,
    state       text,
    pin_code    text,
    is_default  boolean     NOT NULL DEFAULT false,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    archived_at timestamptz,

    CONSTRAINT addresses_kind_check CHECK (kind IN ('HOSTEL', 'HOME', 'OTHER')),
    CONSTRAINT addresses_location_id_check
        CHECK (location_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(location_id) <= 40),
    -- Every text: trimmed, not empty, not too long, no control characters (no line breaks either).
    CONSTRAINT addresses_label_check
        CHECK (label = btrim(label) AND char_length(label) BETWEEN 1 AND 40
               AND label !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_hostel_check
        CHECK (hostel = btrim(hostel) AND char_length(hostel) BETWEEN 1 AND 80
               AND hostel !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_room_check
        CHECK (room = btrim(room) AND char_length(room) BETWEEN 1 AND 20
               AND room !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_house_check
        CHECK (house = btrim(house) AND char_length(house) BETWEEN 1 AND 120
               AND house !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_street_check
        CHECK (street = btrim(street) AND char_length(street) BETWEEN 1 AND 160
               AND street !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_landmark_check
        CHECK (landmark = btrim(landmark) AND char_length(landmark) BETWEEN 1 AND 120
               AND landmark !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_city_check
        CHECK (city = btrim(city) AND char_length(city) BETWEEN 1 AND 80
               AND city !~ '[[:cntrl:]]'),
    CONSTRAINT addresses_state_check
        CHECK (state = btrim(state) AND char_length(state) BETWEEN 1 AND 80
               AND state !~ '[[:cntrl:]]'),
    -- An Indian PIN code: 6 digits, the first is not 0.
    CONSTRAINT addresses_pin_code_check CHECK (pin_code ~ '^[1-9][0-9]{5}$'),
    -- D15: a hostel needs the hostel or block and the room; home and other need house or flat,
    -- street, city, state and PIN code. The landmark is always optional.
    CONSTRAINT addresses_fields_check CHECK (
        CASE kind
            WHEN 'HOSTEL' THEN hostel IS NOT NULL AND room IS NOT NULL
            ELSE house IS NOT NULL AND street IS NOT NULL AND city IS NOT NULL
                 AND state IS NOT NULL AND pin_code IS NOT NULL
        END),
    CONSTRAINT addresses_archived_default_check CHECK (NOT (is_default AND archived_at IS NOT NULL)),
    CONSTRAINT addresses_updated_at_check CHECK (updated_at >= created_at),
    CONSTRAINT addresses_archived_at_check CHECK (archived_at >= created_at)
);

-- At most one default address per user.
CREATE UNIQUE INDEX addresses_one_default_per_user_key ON addresses (user_id) WHERE is_default;
CREATE INDEX addresses_user_id_created_at_idx ON addresses (user_id, created_at);

COMMENT ON TABLE addresses IS
    'Addresses a student saved for pick-up and return (D15). An address used by a booking is '
    'archived, not deleted; visits keep their own copy of the text anyway.';
COMMENT ON COLUMN addresses.id IS 'Random UUID (version 4), made by the API.';
COMMENT ON COLUMN addresses.user_id IS 'The owner. Every read for a student filters by it.';
COMMENT ON COLUMN addresses.kind IS 'HOSTEL, HOME or OTHER, the three buttons of D15.';
COMMENT ON COLUMN addresses.label IS 'Optional short name chosen by the student.';
COMMENT ON COLUMN addresses.location_id IS
    'Campus or city: an id of locations in settings.json, such as lpu.';
COMMENT ON COLUMN addresses.hostel IS 'Hostel or block, such as BH-6. Needed for HOSTEL.';
COMMENT ON COLUMN addresses.room IS 'Room number. Needed for HOSTEL.';
COMMENT ON COLUMN addresses.house IS 'House or flat. Needed for HOME and OTHER.';
COMMENT ON COLUMN addresses.pin_code IS 'Indian PIN code, 6 digits. Needed for HOME and OTHER.';
COMMENT ON COLUMN addresses.is_default IS 'At most one default per user (partial unique index).';
COMMENT ON COLUMN addresses.archived_at IS
    'When the student removed the address. It stays for the bookings that used it. NULL: in use.';

-- ---------------------------------------------------------------------------------------------
-- bookings
-- ---------------------------------------------------------------------------------------------

CREATE TABLE bookings (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version          bigint      NOT NULL DEFAULT 0,
    reference        text        NOT NULL,
    user_id          uuid        NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    plan             text        NOT NULL,
    location_id      text        NOT NULL,
    status           text        NOT NULL DEFAULT 'DRAFT',
    draft_step       integer,
    storage_days     integer     NOT NULL,
    extra_weeks      integer     NOT NULL DEFAULT 0,
    packing          boolean     NOT NULL DEFAULT false,
    whatsapp_updates boolean     NOT NULL DEFAULT false,
    customer_note    text,
    subtotal_paise   bigint      NOT NULL DEFAULT 0,
    discount_paise   bigint      NOT NULL DEFAULT 0,
    total_paise      bigint      NOT NULL DEFAULT 0,
    currency         text        NOT NULL DEFAULT 'INR',
    quote_expires_at timestamptz,
    settings_version text,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    confirmed_at     timestamptz,
    cancelled_at     timestamptz,
    cancel_reason    text,

    -- ECR- and 8 characters of Crockford base32 (no I, L, O or U): 40 random bits.
    CONSTRAINT bookings_reference_check CHECK (reference ~ '^ECR-[0-9A-HJKMNP-TV-Z]{8}$'),
    CONSTRAINT bookings_reference_key UNIQUE (reference),
    CONSTRAINT bookings_plan_check CHECK (plan IN ('BASIC', 'GROUP', 'CUSTOM')),
    CONSTRAINT bookings_location_id_check
        CHECK (location_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(location_id) <= 40),
    CONSTRAINT bookings_status_check CHECK (status IN (
        'DRAFT',
        'AWAITING_PAYMENT',
        'CONFIRMED',
        'PICKED_UP',
        'IN_STORAGE',
        'OUT_FOR_DELIVERY',
        'DELIVERED',
        'CANCELLED',
        'EXPIRED')),
    CONSTRAINT bookings_draft_step_check CHECK (draft_step BETWEEN 1 AND 5),
    CONSTRAINT bookings_storage_days_check CHECK (storage_days BETWEEN 1 AND 366),
    -- The highest number (storage.maxExtraWeeks) is in settings.json and checked by the API.
    CONSTRAINT bookings_extra_weeks_check CHECK (extra_weeks >= 0),
    -- Line breaks are allowed in the note; other control characters are not.
    CONSTRAINT bookings_customer_note_check
        CHECK (customer_note = btrim(customer_note) AND char_length(customer_note) BETWEEN 1 AND 500
               AND customer_note !~ '[\x01-\x09\x0B\x0C\x0E-\x1F\x7F]'),
    CONSTRAINT bookings_subtotal_paise_check CHECK (subtotal_paise >= 0),
    CONSTRAINT bookings_discount_paise_check CHECK (discount_paise >= 0),
    CONSTRAINT bookings_total_paise_check CHECK (total_paise >= 0),
    -- So the discount can never be more than the subtotal.
    CONSTRAINT bookings_total_check CHECK (total_paise = subtotal_paise - discount_paise),
    CONSTRAINT bookings_currency_check CHECK (currency = 'INR'),
    -- SHA-256 of the settings used for the price, in lower-case hex.
    CONSTRAINT bookings_settings_version_check CHECK (settings_version ~ '^[0-9a-f]{64}$'),
    -- A booking that was ever priced for payment keeps the version of its price.
    CONSTRAINT bookings_quoted_check
        CHECK (status IN ('DRAFT', 'CANCELLED', 'EXPIRED') OR settings_version IS NOT NULL),
    CONSTRAINT bookings_quote_expires_at_check
        CHECK (status <> 'AWAITING_PAYMENT' OR quote_expires_at IS NOT NULL),
    -- Confirmed once paid; a booking that was never paid has no confirmed_at.
    CONSTRAINT bookings_confirmed_at_check CHECK (
        CASE
            WHEN status IN ('CONFIRMED', 'PICKED_UP', 'IN_STORAGE', 'OUT_FOR_DELIVERY', 'DELIVERED')
                THEN confirmed_at IS NOT NULL
            WHEN status IN ('DRAFT', 'AWAITING_PAYMENT', 'EXPIRED') THEN confirmed_at IS NULL
            ELSE true
        END),
    CONSTRAINT bookings_cancelled_check CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)),
    CONSTRAINT bookings_cancel_reason_check
        CHECK (cancel_reason IS NULL
               OR cancelled_at IS NOT NULL
               AND cancel_reason = btrim(cancel_reason)
               AND char_length(cancel_reason) BETWEEN 1 AND 200
               AND cancel_reason !~ '[[:cntrl:]]'),
    CONSTRAINT bookings_updated_at_check CHECK (updated_at >= created_at),
    CONSTRAINT bookings_confirmed_at_order_check CHECK (confirmed_at >= created_at),
    CONSTRAINT bookings_cancelled_at_order_check CHECK (cancelled_at >= created_at)
);

CREATE INDEX bookings_user_id_created_at_idx ON bookings (user_id, created_at);
CREATE INDEX bookings_status_idx ON bookings (status);

COMMENT ON TABLE bookings IS
    'One row per booking of a student. A financial record: never deleted while it has a payment, '
    'and its user cannot be deleted (ON DELETE RESTRICT). Prices are a snapshot worked out by the '
    'API when the booking was quoted; a change of settings.json never changes them.';
COMMENT ON COLUMN bookings.id IS 'Random UUID (version 4), made by the API. Never shown to people.';
COMMENT ON COLUMN bookings.reference IS
    'Booking ID shown to the student and on the invoice, such as ECR-7K3M9QXD. Random, so it '
    'cannot be guessed or counted; still, every read for a student also filters by user_id.';
COMMENT ON COLUMN bookings.user_id IS 'The owner. Every read for a student filters by it.';
COMMENT ON COLUMN bookings.plan IS 'BASIC. GROUP and CUSTOM are allowed for Phase 3b, not built.';
COMMENT ON COLUMN bookings.location_id IS 'An id of locations in settings.json, such as lpu.';
COMMENT ON COLUMN bookings.status IS
    'Changed only through BookingStatus, which has the allowed steps. CONFIRMED only after the '
    'signed Razorpay webhook.';
COMMENT ON COLUMN bookings.draft_step IS
    'The step of the booking flow (1 to 5) where the student stopped, to resume a draft (C9).';
COMMENT ON COLUMN bookings.storage_days IS 'Days of storage in the plan (storage.includedDays).';
COMMENT ON COLUMN bookings.extra_weeks IS 'Extra weeks of storage bought with the booking.';
COMMENT ON COLUMN bookings.customer_note IS 'Optional note for the team (C2), at most 500 characters.';
COMMENT ON COLUMN bookings.subtotal_paise IS 'Sum of the price lines that are not discounts.';
COMMENT ON COLUMN bookings.discount_paise IS 'Sum of the discount lines, as a positive number.';
COMMENT ON COLUMN bookings.total_paise IS 'What the student pays: subtotal minus discount.';
COMMENT ON COLUMN bookings.quote_expires_at IS
    'The price is valid until then. After it, the booking is priced again or expires.';
COMMENT ON COLUMN bookings.settings_version IS
    'SHA-256 of the settings.json the price was worked out with, to explain an old price.';
COMMENT ON COLUMN bookings.version IS 'Optimistic locking: an update of an older copy fails.';
COMMENT ON COLUMN bookings.confirmed_at IS 'When the signed webhook confirmed the payment.';
COMMENT ON COLUMN bookings.cancel_reason IS 'Short reason, written by the API or by staff.';

-- ---------------------------------------------------------------------------------------------
-- booking_items
-- ---------------------------------------------------------------------------------------------

CREATE TABLE booking_items (
    id               uuid    PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id       uuid    NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    item_id          text    NOT NULL,
    source           text    NOT NULL,
    quantity         integer NOT NULL,
    unit_price_paise bigint  NOT NULL,

    CONSTRAINT booking_items_item_id_check
        CHECK (item_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(item_id) <= 40),
    CONSTRAINT booking_items_source_check CHECK (source IN ('PLAN_INCLUDED', 'ADD_ON')),
    CONSTRAINT booking_items_quantity_check CHECK (quantity BETWEEN 1 AND 20),
    CONSTRAINT booking_items_unit_price_paise_check CHECK (unit_price_paise >= 0),
    -- Items of the plan are paid by the plan line.
    CONSTRAINT booking_items_included_price_check
        CHECK (source <> 'PLAN_INCLUDED' OR unit_price_paise = 0),
    CONSTRAINT booking_items_booking_item_source_key UNIQUE (booking_id, item_id, source)
);

COMMENT ON TABLE booking_items IS
    'What the student stores: the items of the plan and the add-ons (C2). Deleted with the booking.';
COMMENT ON COLUMN booking_items.item_id IS 'An id of items in settings.json, such as cycle.';
COMMENT ON COLUMN booking_items.source IS 'PLAN_INCLUDED (part of the plan) or ADD_ON (paid extra).';
COMMENT ON COLUMN booking_items.unit_price_paise IS
    'Price of one item when the booking was priced. 0 for items of the plan.';

-- ---------------------------------------------------------------------------------------------
-- booking_price_lines
-- ---------------------------------------------------------------------------------------------

CREATE TABLE booking_price_lines (
    id           uuid    PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id   uuid    NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    position     integer NOT NULL,
    kind         text    NOT NULL,
    label        text    NOT NULL,
    quantity     integer NOT NULL,
    unit_paise   bigint  NOT NULL,
    amount_paise bigint  NOT NULL,

    CONSTRAINT booking_price_lines_position_check CHECK (position BETWEEN 0 AND 49),
    CONSTRAINT booking_price_lines_kind_check CHECK (kind IN (
        'PLAN',
        'ADD_ON',
        'PACKING',
        'EXTRA_WEEKS',
        'VISITS',
        'SHORT_NOTICE_FEE',
        'SAME_DAY_FEE',
        'DISCOUNT_EARLY_BIRD',
        'DISCOUNT_REFERRAL')),
    CONSTRAINT booking_price_lines_label_check
        CHECK (label = btrim(label) AND char_length(label) BETWEEN 1 AND 120
               AND label !~ '[[:cntrl:]]'),
    CONSTRAINT booking_price_lines_quantity_check CHECK (quantity BETWEEN 1 AND 100),
    CONSTRAINT booking_price_lines_amount_check CHECK (amount_paise = unit_paise * quantity),
    -- Only a discount takes money off, and a discount always does.
    CONSTRAINT booking_price_lines_sign_check CHECK (
        CASE
            WHEN kind IN ('DISCOUNT_EARLY_BIRD', 'DISCOUNT_REFERRAL') THEN amount_paise < 0
            ELSE unit_paise >= 0
        END),
    -- The free pick-up and drop-off line of the invoice (D16); a fee has a kind of its own.
    CONSTRAINT booking_price_lines_visits_check CHECK (kind <> 'VISITS' OR amount_paise = 0),
    CONSTRAINT booking_price_lines_booking_position_key UNIQUE (booking_id, position)
);

COMMENT ON TABLE booking_price_lines IS
    'The price breakdown worked out by the API, as shown on the review step (C5) and the invoice '
    '(D16). Replaced as a whole when the booking is priced again. Deleted with the booking.';
COMMENT ON COLUMN booking_price_lines.position IS 'Order on the screen, from 0.';
COMMENT ON COLUMN booking_price_lines.kind IS
    'What the line is for. VISITS is free pick-up and drop-off; DISCOUNT_* lines are negative.';
COMMENT ON COLUMN booking_price_lines.label IS 'Text of the line, such as "Basic Plan · 60 days".';
COMMENT ON COLUMN booking_price_lines.amount_paise IS
    'unit_paise × quantity. Negative only for discounts.';

-- ---------------------------------------------------------------------------------------------
-- visits
-- ---------------------------------------------------------------------------------------------

CREATE TABLE visits (
    id           uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version      bigint      NOT NULL DEFAULT 0,
    booking_id   uuid        NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    kind         text        NOT NULL,
    visit_date   date        NOT NULL,
    slot_id      text        NOT NULL,
    status       text        NOT NULL DEFAULT 'SCHEDULED',
    address_id   uuid        REFERENCES addresses (id) ON DELETE SET NULL,
    address_kind text        NOT NULL,
    location_id  text        NOT NULL,
    hostel       text,
    room         text,
    house        text,
    street       text,
    landmark     text,
    city         text,
    state        text,
    pin_code     text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT visits_kind_check CHECK (kind IN ('PICKUP', 'RETURN')),
    CONSTRAINT visits_booking_kind_key UNIQUE (booking_id, kind),
    CONSTRAINT visits_slot_id_check
        CHECK (slot_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(slot_id) <= 40),
    CONSTRAINT visits_status_check CHECK (status IN ('SCHEDULED', 'DONE', 'MISSED', 'CANCELLED')),
    -- The copy of the address follows the same rules as addresses.
    CONSTRAINT visits_address_kind_check CHECK (address_kind IN ('HOSTEL', 'HOME', 'OTHER')),
    CONSTRAINT visits_location_id_check
        CHECK (location_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(location_id) <= 40),
    CONSTRAINT visits_hostel_check
        CHECK (hostel = btrim(hostel) AND char_length(hostel) BETWEEN 1 AND 80
               AND hostel !~ '[[:cntrl:]]'),
    CONSTRAINT visits_room_check
        CHECK (room = btrim(room) AND char_length(room) BETWEEN 1 AND 20
               AND room !~ '[[:cntrl:]]'),
    CONSTRAINT visits_house_check
        CHECK (house = btrim(house) AND char_length(house) BETWEEN 1 AND 120
               AND house !~ '[[:cntrl:]]'),
    CONSTRAINT visits_street_check
        CHECK (street = btrim(street) AND char_length(street) BETWEEN 1 AND 160
               AND street !~ '[[:cntrl:]]'),
    CONSTRAINT visits_landmark_check
        CHECK (landmark = btrim(landmark) AND char_length(landmark) BETWEEN 1 AND 120
               AND landmark !~ '[[:cntrl:]]'),
    CONSTRAINT visits_city_check
        CHECK (city = btrim(city) AND char_length(city) BETWEEN 1 AND 80
               AND city !~ '[[:cntrl:]]'),
    CONSTRAINT visits_state_check
        CHECK (state = btrim(state) AND char_length(state) BETWEEN 1 AND 80
               AND state !~ '[[:cntrl:]]'),
    CONSTRAINT visits_pin_code_check CHECK (pin_code ~ '^[1-9][0-9]{5}$'),
    CONSTRAINT visits_address_fields_check CHECK (
        CASE address_kind
            WHEN 'HOSTEL' THEN hostel IS NOT NULL AND room IS NOT NULL
            ELSE house IS NOT NULL AND street IS NOT NULL AND city IS NOT NULL
                 AND state IS NOT NULL AND pin_code IS NOT NULL
        END),
    CONSTRAINT visits_updated_at_check CHECK (updated_at >= created_at)
);

CREATE INDEX visits_visit_date_slot_id_idx ON visits (visit_date, slot_id);
-- For ON DELETE SET NULL of address_id, which would otherwise read the whole table.
CREATE INDEX visits_address_id_idx ON visits (address_id) WHERE address_id IS NOT NULL;

COMMENT ON TABLE visits IS
    'The pick-up and the return of a booking: at most one of each. No RETURN row while the '
    'student has not picked a date ("Decide later", C4). Deleted with the booking.';
COMMENT ON COLUMN visits.kind IS 'PICKUP or RETURN.';
COMMENT ON COLUMN visits.visit_date IS 'Local date in Asia/Kolkata (business.timeZone).';
COMMENT ON COLUMN visits.slot_id IS 'An id of visits.timeSlots in settings.json, such as morning.';
COMMENT ON COLUMN visits.address_id IS
    'The saved address the copy was made from, if any. NULL once that address is deleted.';
COMMENT ON COLUMN visits.address_kind IS
    'Copy of the address at booking time, with the columns after it, so the history never changes '
    'when the student edits or removes a saved address.';

-- ---------------------------------------------------------------------------------------------
-- visit_slot_counters
-- ---------------------------------------------------------------------------------------------

CREATE TABLE visit_slot_counters (
    kind       text        NOT NULL,
    visit_date date        NOT NULL,
    slot_id    text        NOT NULL,
    reserved   integer     NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (kind, visit_date, slot_id),
    CONSTRAINT visit_slot_counters_kind_check CHECK (kind IN ('PICKUP', 'RETURN')),
    CONSTRAINT visit_slot_counters_slot_id_check
        CHECK (slot_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(slot_id) <= 40),
    CONSTRAINT visit_slot_counters_reserved_check CHECK (reserved >= 0)
);

COMMENT ON TABLE visit_slot_counters IS
    'How many visits of a kind are reserved in one time slot on one day. Reserve with one '
    'statement, UPDATE ... SET reserved = reserved + 1 WHERE kind = :kind AND visit_date = :date '
    'AND slot_id = :slot AND reserved < :capacity (after INSERT ... ON CONFLICT DO NOTHING of the '
    'row): 0 rows updated means the slot is full. The capacity is visits.slotCapacity of '
    'settings.json. Release with reserved - 1 WHERE reserved > 0. Never read, add and write back.';
COMMENT ON COLUMN visit_slot_counters.reserved IS 'Never below 0 (CHECK).';

-- ---------------------------------------------------------------------------------------------
-- payments
-- ---------------------------------------------------------------------------------------------

CREATE TABLE payments (
    id                  uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version             bigint      NOT NULL DEFAULT 0,
    booking_id          uuid        NOT NULL REFERENCES bookings (id) ON DELETE RESTRICT,
    provider            text        NOT NULL DEFAULT 'RAZORPAY',
    provider_order_id   text        NOT NULL,
    provider_payment_id text,
    amount_paise        bigint      NOT NULL,
    refunded_paise      bigint      NOT NULL DEFAULT 0,
    currency            text        NOT NULL DEFAULT 'INR',
    status              text        NOT NULL DEFAULT 'CREATED',
    method              text,
    failure_reason      text,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    captured_at         timestamptz,

    CONSTRAINT payments_provider_check CHECK (provider = 'RAZORPAY'),
    CONSTRAINT payments_provider_order_id_check
        CHECK (provider_order_id ~ '^order_[A-Za-z0-9]{1,40}$'),
    CONSTRAINT payments_provider_order_id_key UNIQUE (provider_order_id),
    CONSTRAINT payments_provider_payment_id_check
        CHECK (provider_payment_id ~ '^pay_[A-Za-z0-9]{1,40}$'),
    CONSTRAINT payments_provider_payment_id_key UNIQUE (provider_payment_id),
    CONSTRAINT payments_amount_paise_check CHECK (amount_paise > 0),
    CONSTRAINT payments_currency_check CHECK (currency = 'INR'),
    CONSTRAINT payments_status_check CHECK (status IN (
        'CREATED', 'AUTHORIZED', 'CAPTURED', 'FAILED', 'REFUNDED', 'PARTIALLY_REFUNDED')),
    -- Only the kind of method, for the invoice (D16). Never a card number or a UPI id.
    CONSTRAINT payments_method_check
        CHECK (method IN ('UPI', 'CARD', 'NETBANKING', 'WALLET', 'EMI', 'PAYLATER', 'OTHER')),
    -- Short text from the provider. No run of 9 or more digits, so no card or phone number fits.
    CONSTRAINT payments_failure_reason_check
        CHECK (failure_reason = btrim(failure_reason)
               AND char_length(failure_reason) BETWEEN 1 AND 200
               AND failure_reason !~ '[[:cntrl:]]'
               AND failure_reason !~ '[0-9]{9,}'),
    CONSTRAINT payments_paid_check
        CHECK (status NOT IN ('AUTHORIZED', 'CAPTURED', 'REFUNDED', 'PARTIALLY_REFUNDED')
               OR provider_payment_id IS NOT NULL),
    CONSTRAINT payments_captured_at_check
        CHECK ((status IN ('CAPTURED', 'REFUNDED', 'PARTIALLY_REFUNDED')) = (captured_at IS NOT NULL)),
    CONSTRAINT payments_refunded_paise_check CHECK (
        CASE status
            WHEN 'REFUNDED' THEN refunded_paise = amount_paise
            WHEN 'PARTIALLY_REFUNDED' THEN refunded_paise > 0 AND refunded_paise < amount_paise
            ELSE refunded_paise = 0
        END),
    CONSTRAINT payments_updated_at_check CHECK (updated_at >= created_at),
    CONSTRAINT payments_captured_at_order_check CHECK (captured_at >= created_at)
);

CREATE INDEX payments_booking_id_idx ON payments (booking_id);

COMMENT ON TABLE payments IS
    'One row per Razorpay order made for a booking; a booking can have several (a retry after a '
    'failure). Holds ids and amounts only: never card numbers, UPI ids, names, phone numbers or '
    'the raw answers of Razorpay. A booking with a payment cannot be deleted.';
COMMENT ON COLUMN payments.provider_order_id IS 'Razorpay order id (order_...). Unique.';
COMMENT ON COLUMN payments.provider_payment_id IS
    'Razorpay payment id (pay_...), known once the student paid. Unique.';
COMMENT ON COLUMN payments.amount_paise IS 'Amount of the order, the total of the booking.';
COMMENT ON COLUMN payments.refunded_paise IS 'Refunded so far.';
COMMENT ON COLUMN payments.status IS
    'Set from the signed webhook only, never from what the browser says.';
COMMENT ON COLUMN payments.method IS 'UPI, CARD, NETBANKING, ...: the kind only, for the invoice.';
COMMENT ON COLUMN payments.failure_reason IS 'Short reason of a failure, without personal data.';
COMMENT ON COLUMN payments.captured_at IS 'When Razorpay captured the money ("Paid on", D16).';

-- ---------------------------------------------------------------------------------------------
-- payment_webhook_events
-- ---------------------------------------------------------------------------------------------

CREATE TABLE payment_webhook_events (
    id                bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider          text        NOT NULL DEFAULT 'RAZORPAY',
    provider_event_id text        NOT NULL,
    event_type        text        NOT NULL,
    received_at       timestamptz NOT NULL DEFAULT now(),
    processed_at      timestamptz,
    outcome           text,
    payload_sha256    bytea       NOT NULL,

    CONSTRAINT payment_webhook_events_provider_check CHECK (provider = 'RAZORPAY'),
    CONSTRAINT payment_webhook_events_provider_event_id_check
        CHECK (provider_event_id ~ '^[A-Za-z0-9_-]{1,64}$'),
    -- The second insert of the same event fails: that is how a repeated webhook is found.
    CONSTRAINT payment_webhook_events_provider_event_id_key UNIQUE (provider, provider_event_id),
    CONSTRAINT payment_webhook_events_event_type_check
        CHECK (event_type ~ '^[a-z_]+(\.[a-z_]+)*$' AND char_length(event_type) <= 64),
    CONSTRAINT payment_webhook_events_outcome_check
        CHECK (outcome IN ('PROCESSED', 'IGNORED', 'FAILED')),
    CONSTRAINT payment_webhook_events_processed_check
        CHECK ((processed_at IS NULL) = (outcome IS NULL)),
    CONSTRAINT payment_webhook_events_payload_sha256_check CHECK (octet_length(payload_sha256) = 32),
    CONSTRAINT payment_webhook_events_processed_at_check CHECK (processed_at >= received_at)
);

CREATE INDEX payment_webhook_events_received_at_idx ON payment_webhook_events (received_at);

COMMENT ON TABLE payment_webhook_events IS
    'Razorpay webhooks whose signature was valid, one row per event id, so a repeated event is '
    'handled once. A webhook with a wrong signature is not stored here: it is an audit event '
    '(WEBHOOK_REJECTED). The payload itself is never stored, only its hash.';
COMMENT ON COLUMN payment_webhook_events.id IS 'Counting number. It never leaves the server.';
COMMENT ON COLUMN payment_webhook_events.provider_event_id IS
    'The event id Razorpay sends in X-Razorpay-Event-Id. Unique per provider.';
COMMENT ON COLUMN payment_webhook_events.event_type IS 'Such as payment.captured or order.paid.';
COMMENT ON COLUMN payment_webhook_events.outcome IS
    'PROCESSED, IGNORED (nothing to do) or FAILED. NULL while it is being handled.';
COMMENT ON COLUMN payment_webhook_events.payload_sha256 IS
    'SHA-256 of the raw body, to recognise the same event. The body has personal data, so it is '
    'not kept.';

-- ---------------------------------------------------------------------------------------------
-- audit_events: booking, payment and address events
-- ---------------------------------------------------------------------------------------------

-- The trigger audit_events_append_only is not touched: stored events still cannot be changed.
ALTER TABLE audit_events DROP CONSTRAINT audit_events_type_check;
ALTER TABLE audit_events ADD CONSTRAINT audit_events_type_check CHECK (type IN (
    'SIGN_UP',
    'PHONE_VERIFIED',
    'EMAIL_VERIFIED',
    'OTP_SENT',
    'OTP_FAILED',
    'LOGIN_SUCCEEDED',
    'LOGIN_FAILED',
    'LOGOUT',
    'REFRESH_TOKEN_REUSED',
    'SESSION_REVOKED',
    'PASSWORD_CHANGED',
    'ACCOUNT_LOCKED',
    'ACCOUNT_UNLOCKED',
    'ACCOUNT_DISABLED',
    'PROFILE_UPDATED',
    'ROLE_CHANGED',
    'BOOKING_CREATED',
    'BOOKING_UPDATED',
    'BOOKING_QUOTED',
    'BOOKING_CONFIRMED',
    'BOOKING_STATUS_CHANGED',
    'BOOKING_CANCELLED',
    'BOOKING_EXPIRED',
    'PAYMENT_ORDER_CREATED',
    'PAYMENT_CAPTURED',
    'PAYMENT_FAILED',
    'PAYMENT_REFUNDED',
    'WEBHOOK_REJECTED',
    'ADDRESS_CREATED',
    'ADDRESS_UPDATED',
    'ADDRESS_ARCHIVED'));

COMMENT ON TABLE audit_events IS
    'What happened to accounts, sessions, addresses, bookings and payments, and when. Rows are '
    'never changed; only user_id is cleared when the user is deleted. Never holds passwords, OTP '
    'codes, tokens, card numbers or UPI ids.';
