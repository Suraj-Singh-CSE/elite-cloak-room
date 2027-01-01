-- The student dashboard (part 4.0): the timeline of a booking, handover codes of visits, extra
-- charges on a paid booking (extend storage, a later return), notification preferences, support
-- issues and payment receipts. Written for PostgreSQL 16 and newer.
-- Never change this file once it is on develop: add a new V<n>__... file instead.
-- All times are timestamptz, stored in UTC; dates are dates in Asia/Kolkata. Money is in whole
-- paise (bigint). No table here holds a phone number, an email address, a card number or a UPI id.

-- ---------------------------------------------------------------------------------------------
-- booking_status_events (D2 timeline)
-- ---------------------------------------------------------------------------------------------

CREATE SEQUENCE booking_status_events_id_seq AS bigint;

CREATE TABLE booking_status_events (
    id          bigint      PRIMARY KEY DEFAULT nextval('booking_status_events_id_seq'),
    booking_id  uuid        NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    from_status text,
    to_status   text        NOT NULL,
    actor       text        NOT NULL,
    note        text,
    occurred_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT booking_status_events_from_status_check CHECK (from_status IN (
        'DRAFT',
        'AWAITING_PAYMENT',
        'CONFIRMED',
        'PICKED_UP',
        'IN_STORAGE',
        'OUT_FOR_DELIVERY',
        'DELIVERED',
        'CANCELLED',
        'EXPIRED')),
    CONSTRAINT booking_status_events_to_status_check CHECK (to_status IN (
        'DRAFT',
        'AWAITING_PAYMENT',
        'CONFIRMED',
        'PICKED_UP',
        'IN_STORAGE',
        'OUT_FOR_DELIVERY',
        'DELIVERED',
        'CANCELLED',
        'EXPIRED')),
    -- The table of BookingStatus, once more: a change it does not allow cannot be recorded.
    -- from_status is NULL only for the first event of a booking.
    CONSTRAINT booking_status_events_transition_check CHECK (
        from_status IS NULL
        OR from_status || '>' || to_status IN (
            'DRAFT>AWAITING_PAYMENT', 'DRAFT>CANCELLED', 'DRAFT>EXPIRED',
            'AWAITING_PAYMENT>CONFIRMED', 'AWAITING_PAYMENT>DRAFT',
            'AWAITING_PAYMENT>CANCELLED', 'AWAITING_PAYMENT>EXPIRED',
            'CONFIRMED>PICKED_UP', 'CONFIRMED>CANCELLED',
            'PICKED_UP>IN_STORAGE',
            'IN_STORAGE>OUT_FOR_DELIVERY',
            'OUT_FOR_DELIVERY>DELIVERED', 'OUT_FOR_DELIVERY>IN_STORAGE')),
    CONSTRAINT booking_status_events_actor_check
        CHECK (actor IN ('STUDENT', 'SYSTEM', 'STAFF', 'WEBHOOK')),
    -- Short, one line, and no run of 9 or more digits, so no phone or card number fits.
    CONSTRAINT booking_status_events_note_check
        CHECK (note = btrim(note) AND char_length(note) BETWEEN 1 AND 120
               AND note !~ '[[:cntrl:]]' AND note !~ '[0-9]{9,}')
);

ALTER SEQUENCE booking_status_events_id_seq OWNED BY booking_status_events.id;

CREATE INDEX booking_status_events_booking_id_id_idx ON booking_status_events (booking_id, id);
-- One first event per booking.
CREATE UNIQUE INDEX booking_status_events_one_first_key
    ON booking_status_events (booking_id) WHERE from_status IS NULL;

COMMENT ON TABLE booking_status_events IS
    'Every change of bookings.status, one row each, written in the same transaction as the change '
    '(the timeline of D2). Rows are never changed. At commit, a constraint trigger on bookings '
    'checks that the newest event of a booking ends at its status, so a status cannot change '
    'without its event.';
COMMENT ON COLUMN booking_status_events.id IS
    'Counting number, the order of the events of a booking. It never leaves the server.';
COMMENT ON COLUMN booking_status_events.from_status IS
    'The status before. NULL for the first event (the booking was made), once per booking.';
COMMENT ON COLUMN booking_status_events.to_status IS 'The status after; the same list as bookings.';
COMMENT ON COLUMN booking_status_events.actor IS
    'Who made the change: STUDENT, SYSTEM (a job), STAFF or WEBHOOK (Razorpay, signed).';
COMMENT ON COLUMN booking_status_events.note IS
    'Optional short text written in the code, such as "Price expired". Never personal data.';
COMMENT ON COLUMN booking_status_events.occurred_at IS 'When the status changed.';

CREATE FUNCTION booking_status_events_refuse_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'booking_status_events rows cannot be changed' USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER booking_status_events_append_only
    BEFORE UPDATE ON booking_status_events
    FOR EACH ROW EXECUTE FUNCTION booking_status_events_refuse_change();

-- Bookings made before this migration get one event for the status they have now.
INSERT INTO booking_status_events (booking_id, from_status, to_status, actor, note, occurred_at)
SELECT id, NULL, status, 'SYSTEM', 'Recorded when the timeline was added', updated_at
FROM bookings
ORDER BY created_at, id;

-- At commit: the newest event of the booking must end at its status. Deferred, because the API
-- writes the event and the booking in one flush, in either order.
CREATE FUNCTION bookings_check_status_event() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    current_status text;
    last_status    text;
BEGIN
    SELECT status INTO current_status FROM bookings WHERE id = NEW.id;
    IF NOT FOUND THEN
        RETURN NULL;
    END IF;
    SELECT to_status INTO last_status
    FROM booking_status_events
    WHERE booking_id = NEW.id
    ORDER BY id DESC
    LIMIT 1;
    IF last_status IS DISTINCT FROM current_status THEN
        RAISE EXCEPTION 'bookings_status_event_check: a status changed without its booking_status_events row'
            USING ERRCODE = 'integrity_constraint_violation',
                  CONSTRAINT = 'bookings_status_event_check';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER bookings_status_event_on_insert
    AFTER INSERT ON bookings
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION bookings_check_status_event();

CREATE CONSTRAINT TRIGGER bookings_status_event_on_update
    AFTER UPDATE OF status ON bookings
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    WHEN (OLD.status IS DISTINCT FROM NEW.status)
    EXECUTE FUNCTION bookings_check_status_event();

-- For the foreign key of support_issues (booking_id, user_id): an issue names only a booking of
-- its own user.
ALTER TABLE bookings ADD CONSTRAINT bookings_id_user_id_key UNIQUE (id, user_id);

-- ---------------------------------------------------------------------------------------------
-- visit_handover_codes (D2: the code shown at pick-up and drop-off)
-- ---------------------------------------------------------------------------------------------

CREATE TABLE visit_handover_codes (
    visit_id        uuid        PRIMARY KEY REFERENCES visits (id) ON DELETE CASCADE,
    version         bigint      NOT NULL DEFAULT 0,
    code_hash       bytea       NOT NULL,
    code_nonce      bytea       NOT NULL,
    code_ciphertext bytea       NOT NULL,
    issued_at       timestamptz NOT NULL DEFAULT now(),
    verified_at     timestamptz,
    failed_attempts integer     NOT NULL DEFAULT 0,
    locked_until    timestamptz,

    -- HMAC-SHA256: 32 bytes. AES-GCM: a 12-byte nonce; 6 digits and a 16-byte tag.
    CONSTRAINT visit_handover_codes_code_hash_check CHECK (octet_length(code_hash) = 32),
    CONSTRAINT visit_handover_codes_code_nonce_check CHECK (octet_length(code_nonce) = 12),
    CONSTRAINT visit_handover_codes_code_ciphertext_check
        CHECK (octet_length(code_ciphertext) = 22),
    CONSTRAINT visit_handover_codes_failed_attempts_check CHECK (failed_attempts BETWEEN 0 AND 10),
    CONSTRAINT visit_handover_codes_verified_at_check CHECK (verified_at >= issued_at),
    CONSTRAINT visit_handover_codes_locked_until_check CHECK (locked_until > issued_at),
    -- A code that was used is not locked any more.
    CONSTRAINT visit_handover_codes_verified_lock_check
        CHECK (verified_at IS NULL OR locked_until IS NULL)
);

COMMENT ON TABLE visit_handover_codes IS
    'The 6-digit code a student shows the team at a pick-up or a return, at most one per visit, '
    'made by HandoverCodes. Never the code in plain text: an HMAC to check it, and a copy '
    'encrypted with AES-256-GCM under a key derived from APP_PEPPER and the visit id, so the '
    'owner can see it again. A table of its own so that wrong tries never change the visit row.';
COMMENT ON COLUMN visit_handover_codes.code_hash IS
    'HMAC-SHA256 of the visit id and the code, with the key of Pepper.Use.HANDOVER_CODE.';
COMMENT ON COLUMN visit_handover_codes.code_nonce IS 'Random AES-GCM nonce, new for every code.';
COMMENT ON COLUMN visit_handover_codes.code_ciphertext IS
    'The code encrypted with AES-256-GCM (key: HMAC of Pepper.Use.HANDOVER_CODE_KEY and the visit '
    'id; associated data: the visit id). Only the owner''s reads decrypt it.';
COMMENT ON COLUMN visit_handover_codes.issued_at IS 'When this code was made; a new code replaces it.';
COMMENT ON COLUMN visit_handover_codes.verified_at IS 'When the team checked it. Used once.';
COMMENT ON COLUMN visit_handover_codes.failed_attempts IS
    'Wrong tries since the code was made. 5 lock it for 15 minutes; 10 end it (a new code is needed).';
COMMENT ON COLUMN visit_handover_codes.locked_until IS 'No check before this time. NULL: not locked.';

-- ---------------------------------------------------------------------------------------------
-- booking_charges and booking_charge_lines (D3 a later return, D4 extend storage)
-- ---------------------------------------------------------------------------------------------

CREATE TABLE booking_charges (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version          bigint      NOT NULL DEFAULT 0,
    booking_id       uuid        NOT NULL REFERENCES bookings (id) ON DELETE RESTRICT,
    kind             text        NOT NULL,
    status           text        NOT NULL DEFAULT 'PENDING_PAYMENT',
    extra_weeks      integer     NOT NULL,
    amount_paise     bigint      NOT NULL,
    currency         text        NOT NULL DEFAULT 'INR',
    return_date      date,
    return_slot_id   text,
    quote_expires_at timestamptz NOT NULL,
    settings_version text        NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    paid_at          timestamptz,

    CONSTRAINT booking_charges_kind_check CHECK (kind IN ('EXTEND_STORAGE', 'RETURN_CHANGE')),
    CONSTRAINT booking_charges_status_check
        CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'CANCELLED', 'EXPIRED')),
    -- The highest number (storage.maxExtraWeeks) is in settings.json and checked by the API.
    CONSTRAINT booking_charges_extra_weeks_check CHECK (extra_weeks >= 1),
    CONSTRAINT booking_charges_amount_paise_check CHECK (amount_paise > 0),
    CONSTRAINT booking_charges_currency_check CHECK (currency = 'INR'),
    CONSTRAINT booking_charges_return_slot_id_check
        CHECK (return_slot_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(return_slot_id) <= 40),
    -- A later return names its new date and slot; extending storage names neither.
    CONSTRAINT booking_charges_return_check CHECK (
        CASE kind
            WHEN 'RETURN_CHANGE' THEN return_date IS NOT NULL AND return_slot_id IS NOT NULL
            ELSE return_date IS NULL AND return_slot_id IS NULL
        END),
    CONSTRAINT booking_charges_settings_version_check CHECK (settings_version ~ '^[0-9a-f]{64}$'),
    CONSTRAINT booking_charges_paid_check CHECK ((status = 'PAID') = (paid_at IS NOT NULL)),
    CONSTRAINT booking_charges_quote_expires_at_check CHECK (quote_expires_at > created_at),
    CONSTRAINT booking_charges_updated_at_check CHECK (updated_at >= created_at),
    CONSTRAINT booking_charges_paid_at_check CHECK (paid_at >= created_at),
    -- For the foreign key of payments (charge_id, booking_id).
    CONSTRAINT booking_charges_id_booking_id_key UNIQUE (id, booking_id)
);

CREATE INDEX booking_charges_booking_id_created_at_idx ON booking_charges (booking_id, created_at);
-- At most one charge waiting for payment per booking: two tabs cannot extend twice at once.
CREATE UNIQUE INDEX booking_charges_one_pending_key
    ON booking_charges (booking_id) WHERE status = 'PENDING_PAYMENT';
-- For the expiry of unpaid charges.
CREATE INDEX booking_charges_pending_expires_idx
    ON booking_charges (quote_expires_at) WHERE status = 'PENDING_PAYMENT';

COMMENT ON TABLE booking_charges IS
    'Extra money on a booking that is paid already: more weeks of storage (D4), or a return moved '
    'past the end of storage (D3). Priced by the server like a booking; the booking changes only '
    'once the signed webhook says the charge was paid. A financial record: never deleted while '
    'it has a payment.';
COMMENT ON COLUMN booking_charges.kind IS 'EXTEND_STORAGE (D4) or RETURN_CHANGE (D3).';
COMMENT ON COLUMN booking_charges.status IS
    'PENDING_PAYMENT, then PAID (signed webhook), CANCELLED (the student or a newer charge) or '
    'EXPIRED (not paid in time). At most one PENDING_PAYMENT per booking.';
COMMENT ON COLUMN booking_charges.extra_weeks IS 'Weeks added to the storage by this charge, 1 or more.';
COMMENT ON COLUMN booking_charges.amount_paise IS 'What the student pays: the sum of its lines.';
COMMENT ON COLUMN booking_charges.return_date IS
    'RETURN_CHANGE only: the new return date (Asia/Kolkata), applied when the charge is paid.';
COMMENT ON COLUMN booking_charges.return_slot_id IS
    'RETURN_CHANGE only: an id of visits.timeSlots in settings.json.';
COMMENT ON COLUMN booking_charges.quote_expires_at IS 'The price may be paid until then.';
COMMENT ON COLUMN booking_charges.settings_version IS
    'SHA-256 of the settings.json the price was worked out with.';
COMMENT ON COLUMN booking_charges.paid_at IS 'When the signed webhook confirmed the payment.';

CREATE TABLE booking_charge_lines (
    id           uuid    PRIMARY KEY DEFAULT gen_random_uuid(),
    charge_id    uuid    NOT NULL REFERENCES booking_charges (id) ON DELETE CASCADE,
    position     integer NOT NULL,
    kind         text    NOT NULL,
    label        text    NOT NULL,
    quantity     integer NOT NULL,
    unit_paise   bigint  NOT NULL,
    amount_paise bigint  NOT NULL,

    CONSTRAINT booking_charge_lines_position_check CHECK (position BETWEEN 0 AND 19),
    CONSTRAINT booking_charge_lines_kind_check
        CHECK (kind IN ('EXTRA_WEEKS', 'SHORT_NOTICE_FEE', 'SAME_DAY_FEE')),
    CONSTRAINT booking_charge_lines_label_check
        CHECK (label = btrim(label) AND char_length(label) BETWEEN 1 AND 120
               AND label !~ '[[:cntrl:]]'),
    CONSTRAINT booking_charge_lines_quantity_check CHECK (quantity BETWEEN 1 AND 100),
    -- No discounts on a charge: every line adds money.
    CONSTRAINT booking_charge_lines_unit_paise_check CHECK (unit_paise >= 0),
    CONSTRAINT booking_charge_lines_amount_check CHECK (amount_paise = unit_paise * quantity),
    CONSTRAINT booking_charge_lines_charge_position_key UNIQUE (charge_id, position)
);

COMMENT ON TABLE booking_charge_lines IS
    'The price breakdown of a charge, such as "4 weeks × ₹149" (D4), for the summary and the '
    'receipt. Written once with the charge; a new price is a new charge. Deleted with the charge.';
COMMENT ON COLUMN booking_charge_lines.kind IS 'EXTRA_WEEKS, SHORT_NOTICE_FEE or SAME_DAY_FEE.';
COMMENT ON COLUMN booking_charge_lines.amount_paise IS 'unit_paise × quantity, never negative.';

-- ---------------------------------------------------------------------------------------------
-- payments: a payment is for the booking itself or for one of its charges
-- ---------------------------------------------------------------------------------------------

ALTER TABLE payments
    ADD COLUMN charge_id uuid,
    -- MATCH SIMPLE: with charge_id NULL nothing is checked (a payment of the booking itself);
    -- otherwise the charge must exist and belong to the same booking.
    ADD CONSTRAINT payments_charge_fkey FOREIGN KEY (charge_id, booking_id)
        REFERENCES booking_charges (id, booking_id) ON DELETE RESTRICT;

CREATE INDEX payments_charge_id_idx ON payments (charge_id) WHERE charge_id IS NOT NULL;

COMMENT ON COLUMN payments.charge_id IS
    'NULL: the payment of the booking itself (its total). Otherwise the one booking_charges row it '
    'pays, of the same booking (foreign key on charge_id and booking_id).';
COMMENT ON COLUMN payments.amount_paise IS
    'Amount of the order: the total of the booking, or the amount of the charge.';

-- ---------------------------------------------------------------------------------------------
-- users: notification preferences (D7)
-- ---------------------------------------------------------------------------------------------

ALTER TABLE users
    ADD COLUMN email_receipts         boolean NOT NULL DEFAULT true,
    ADD COLUMN sms_reminders          boolean NOT NULL DEFAULT false,
    ADD COLUMN offers_and_referrals   boolean NOT NULL DEFAULT false,
    ADD COLUMN preferences_updated_at timestamptz,
    ADD CONSTRAINT users_preferences_updated_at_check
        CHECK (preferences_updated_at >= created_at);

COMMENT ON COLUMN users.email_receipts IS
    'D7 "Email receipts": receipts and booking copies by email. On by default: it is part of the '
    'service, and it needs a verified email anyway.';
COMMENT ON COLUMN users.sms_reminders IS 'D7 "SMS reminders", a backup if WhatsApp fails. Off by default.';
COMMENT ON COLUMN users.offers_and_referrals IS
    'D7 "Offers & referrals": discounts and news. Marketing, so off unless the person turns it on.';
COMMENT ON COLUMN users.preferences_updated_at IS
    'When the person last changed a notification toggle (these four, whatsapp_updates included). '
    'NULL: never changed since sign-up. updated_at moves too.';

-- ---------------------------------------------------------------------------------------------
-- support_issues (D13)
-- ---------------------------------------------------------------------------------------------

CREATE TABLE support_issues (
    id          uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version     bigint      NOT NULL DEFAULT 0,
    reference   text        NOT NULL,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    booking_id  uuid,
    item_id     text,
    category    text        NOT NULL,
    subject     text        NOT NULL,
    message     text        NOT NULL,
    status      text        NOT NULL DEFAULT 'OPEN',
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    resolved_at timestamptz,

    -- ISS- and 8 characters of Crockford base32, like a Booking ID.
    CONSTRAINT support_issues_reference_check CHECK (reference ~ '^ISS-[0-9A-HJKMNP-TV-Z]{8}$'),
    CONSTRAINT support_issues_reference_key UNIQUE (reference),
    -- The booking must be one of the same user. MATCH SIMPLE: no booking, nothing to check.
    CONSTRAINT support_issues_booking_fkey FOREIGN KEY (booking_id, user_id)
        REFERENCES bookings (id, user_id) ON DELETE RESTRICT,
    CONSTRAINT support_issues_item_id_check
        CHECK (item_id ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$' AND char_length(item_id) <= 40),
    -- An item is always an item of a booking.
    CONSTRAINT support_issues_item_booking_check CHECK (item_id IS NULL OR booking_id IS NOT NULL),
    CONSTRAINT support_issues_category_check
        CHECK (category IN ('DAMAGED_ITEM', 'MISSING_ITEM', 'WRONG_ITEM', 'OTHER')),
    CONSTRAINT support_issues_subject_check
        CHECK (subject = btrim(subject) AND char_length(subject) BETWEEN 1 AND 120
               AND subject !~ '[[:cntrl:]]'),
    -- Line breaks are allowed in the message; other control characters are not.
    CONSTRAINT support_issues_message_check
        CHECK (message = btrim(message) AND char_length(message) BETWEEN 1 AND 2000
               AND message !~ '[\x01-\x09\x0B\x0C\x0E-\x1F\x7F]'),
    CONSTRAINT support_issues_status_check
        CHECK (status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED', 'CLOSED')),
    CONSTRAINT support_issues_resolved_check
        CHECK ((status IN ('RESOLVED', 'CLOSED')) = (resolved_at IS NOT NULL)),
    CONSTRAINT support_issues_updated_at_check CHECK (updated_at >= created_at),
    CONSTRAINT support_issues_resolved_at_check CHECK (resolved_at >= created_at)
);

CREATE INDEX support_issues_user_id_created_at_idx ON support_issues (user_id, created_at);
CREATE INDEX support_issues_booking_id_idx ON support_issues (booking_id) WHERE booking_id IS NOT NULL;
CREATE INDEX support_issues_status_created_at_idx ON support_issues (status, created_at);

COMMENT ON TABLE support_issues IS
    'A problem a student raised (D13). Photos are not stored in Phase 4: they wait for the private '
    'photo storage of the Staff app. The user cannot be deleted while it has issues.';
COMMENT ON COLUMN support_issues.reference IS
    'Issue ID shown to the student, such as ISS-7K3M9QXD. Random; every read for a student also '
    'filters by user_id.';
COMMENT ON COLUMN support_issues.user_id IS 'The owner. Every read for a student filters by it.';
COMMENT ON COLUMN support_issues.booking_id IS
    'The booking concerned, always one of the same user, or NULL for a general question.';
COMMENT ON COLUMN support_issues.item_id IS
    'An id of items in settings.json, such as cycle, that the booking stores. NULL: the whole booking.';
COMMENT ON COLUMN support_issues.category IS
    'D13 "What''s the problem?": DAMAGED_ITEM, MISSING_ITEM, WRONG_ITEM or OTHER.';
COMMENT ON COLUMN support_issues.message IS
    'What the student wrote, at most 2000 characters; line breaks allowed.';
COMMENT ON COLUMN support_issues.status IS 'OPEN, IN_PROGRESS, RESOLVED or CLOSED. See SupportIssueStatus.';
COMMENT ON COLUMN support_issues.resolved_at IS 'When it became RESOLVED or CLOSED. NULL while open.';

-- ---------------------------------------------------------------------------------------------
-- receipt_counters, receipts and receipt_lines (D10, D16)
-- ---------------------------------------------------------------------------------------------

CREATE TABLE receipt_counters (
    financial_year text        PRIMARY KEY,
    last_number    integer     NOT NULL,
    updated_at     timestamptz NOT NULL DEFAULT now(),

    -- Indian financial year, April to March, such as 2026-27.
    CONSTRAINT receipt_counters_financial_year_check
        CHECK (financial_year ~ '^[0-9]{4}-[0-9]{2}$'
               AND (substr(financial_year, 1, 4)::integer + 1) % 100
                   = substr(financial_year, 6, 2)::integer),
    CONSTRAINT receipt_counters_last_number_check CHECK (last_number BETWEEN 1 AND 999999)
);

COMMENT ON TABLE receipt_counters IS
    'The last receipt number of each financial year. Taken only with INSERT ... ON CONFLICT DO '
    'UPDATE SET last_number = last_number + 1 RETURNING last_number, in the transaction that '
    'stores the receipt: the row stays locked until it ends, and a rollback gives the number back, '
    'so numbers have no gaps and no duplicates. Never read, add and write back.';
COMMENT ON COLUMN receipt_counters.financial_year IS 'April to March in Asia/Kolkata, such as 2026-27.';
COMMENT ON COLUMN receipt_counters.last_number IS 'The number of the last receipt of that year.';

CREATE TABLE receipts (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id        uuid        NOT NULL REFERENCES payments (id) ON DELETE RESTRICT,
    financial_year    text        NOT NULL,
    sequence          integer     NOT NULL,
    number            text        NOT NULL,
    issued_at         timestamptz NOT NULL DEFAULT now(),
    booking_reference text        NOT NULL,
    payer_name        text        NOT NULL,
    service_from      date,
    service_to        date,
    subtotal_paise    bigint      NOT NULL,
    discount_paise    bigint      NOT NULL,
    amount_paise      bigint      NOT NULL,
    currency          text        NOT NULL DEFAULT 'INR',
    payment_method    text,
    paid_at           timestamptz NOT NULL,

    -- One receipt per payment.
    CONSTRAINT receipts_payment_id_key UNIQUE (payment_id),
    CONSTRAINT receipts_financial_year_check
        CHECK (financial_year ~ '^[0-9]{4}-[0-9]{2}$'
               AND (substr(financial_year, 1, 4)::integer + 1) % 100
                   = substr(financial_year, 6, 2)::integer),
    CONSTRAINT receipts_sequence_check CHECK (sequence BETWEEN 1 AND 999999),
    CONSTRAINT receipts_financial_year_sequence_key UNIQUE (financial_year, sequence),
    -- RCPT-2026-27-000001: the year and the sequence, nothing else.
    CONSTRAINT receipts_number_check
        CHECK (number = 'RCPT-' || financial_year || '-' || lpad(sequence::text, 6, '0')),
    CONSTRAINT receipts_number_key UNIQUE (number),
    CONSTRAINT receipts_booking_reference_check
        CHECK (booking_reference ~ '^ECR-[0-9A-HJKMNP-TV-Z]{8}$'),
    CONSTRAINT receipts_payer_name_check
        CHECK (payer_name = btrim(payer_name) AND char_length(payer_name) BETWEEN 1 AND 100
               AND payer_name !~ '[[:cntrl:]]'),
    CONSTRAINT receipts_service_check CHECK (service_to >= service_from),
    CONSTRAINT receipts_service_to_check CHECK (service_to IS NULL OR service_from IS NOT NULL),
    CONSTRAINT receipts_subtotal_paise_check CHECK (subtotal_paise >= 0),
    CONSTRAINT receipts_discount_paise_check CHECK (discount_paise >= 0),
    CONSTRAINT receipts_amount_paise_check CHECK (amount_paise > 0),
    CONSTRAINT receipts_total_check CHECK (amount_paise = subtotal_paise - discount_paise),
    CONSTRAINT receipts_currency_check CHECK (currency = 'INR'),
    CONSTRAINT receipts_payment_method_check
        CHECK (payment_method IN ('UPI', 'CARD', 'NETBANKING', 'WALLET', 'EMI', 'PAYLATER', 'OTHER')),
    CONSTRAINT receipts_issued_at_check CHECK (issued_at >= paid_at)
);

CREATE INDEX receipts_issued_at_idx ON receipts (issued_at);

COMMENT ON TABLE receipts IS
    'A payment receipt (D10, D16), one per captured payment, made by Receipts.issueFor. Not a GST '
    'tax invoice: the GST details of the business are not confirmed. What it shows is frozen here '
    'when it is issued and never changes (a trigger refuses changes): later edits of the account '
    'or the booking do not reach an issued receipt. No phone, email, address, card or UPI id.';
COMMENT ON COLUMN receipts.payment_id IS 'The captured payment. Unique: one receipt per payment.';
COMMENT ON COLUMN receipts.financial_year IS
    'Indian financial year of issued_at in Asia/Kolkata (1 April to 31 March), such as 2026-27.';
COMMENT ON COLUMN receipts.sequence IS 'Consecutive within the financial year, from 1, no gaps.';
COMMENT ON COLUMN receipts.number IS 'Receipt number shown to the student, such as RCPT-2026-27-000001.';
COMMENT ON COLUMN receipts.booking_reference IS 'Copy of the Booking ID at issue time.';
COMMENT ON COLUMN receipts.payer_name IS 'Copy of the full name at issue time ("Billed to").';
COMMENT ON COLUMN receipts.service_from IS 'First day of storage (the pick-up date), if known.';
COMMENT ON COLUMN receipts.service_to IS 'Last day of storage, if known.';
COMMENT ON COLUMN receipts.amount_paise IS 'What was paid: the amount of the payment, the sum of the lines.';
COMMENT ON COLUMN receipts.payment_method IS 'The kind of method only, such as UPI.';
COMMENT ON COLUMN receipts.paid_at IS 'When Razorpay captured the money ("Paid on").';

CREATE TABLE receipt_lines (
    id           uuid    PRIMARY KEY DEFAULT gen_random_uuid(),
    receipt_id   uuid    NOT NULL REFERENCES receipts (id) ON DELETE RESTRICT,
    position     integer NOT NULL,
    label        text    NOT NULL,
    quantity     integer NOT NULL,
    unit_paise   bigint  NOT NULL,
    amount_paise bigint  NOT NULL,

    CONSTRAINT receipt_lines_position_check CHECK (position BETWEEN 0 AND 49),
    CONSTRAINT receipt_lines_label_check
        CHECK (label = btrim(label) AND char_length(label) BETWEEN 1 AND 120
               AND label !~ '[[:cntrl:]]'),
    CONSTRAINT receipt_lines_quantity_check CHECK (quantity BETWEEN 1 AND 100),
    CONSTRAINT receipt_lines_amount_check CHECK (amount_paise = unit_paise * quantity),
    CONSTRAINT receipt_lines_receipt_position_key UNIQUE (receipt_id, position)
);

COMMENT ON TABLE receipt_lines IS
    'Frozen copy of the price lines a receipt shows (description, quantity, rate, amount). A '
    'discount is a negative line. Never changed or deleted.';
COMMENT ON COLUMN receipt_lines.amount_paise IS 'unit_paise × quantity. Negative only for a discount.';

CREATE FUNCTION receipts_refuse_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION '% rows cannot be changed or deleted', TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER receipts_append_only
    BEFORE UPDATE OR DELETE ON receipts
    FOR EACH ROW EXECUTE FUNCTION receipts_refuse_change();

CREATE TRIGGER receipt_lines_append_only
    BEFORE UPDATE OR DELETE ON receipt_lines
    FOR EACH ROW EXECUTE FUNCTION receipts_refuse_change();

-- ---------------------------------------------------------------------------------------------
-- audit_events: dashboard events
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
    'ADDRESS_ARCHIVED',
    'HANDOVER_CODE_ISSUED',
    'HANDOVER_CODE_VERIFIED',
    'HANDOVER_CODE_FAILED',
    'CHARGE_CREATED',
    'CHARGE_PAID',
    'CHARGE_EXPIRED',
    'CHARGE_CANCELLED',
    'ISSUE_CREATED',
    'ISSUE_UPDATED',
    'RECEIPT_ISSUED',
    'PREFERENCES_UPDATED',
    'PHONE_CHANGED',
    'ACCOUNT_DELETED'));

COMMENT ON TABLE audit_events IS
    'What happened to accounts, sessions, addresses, bookings, payments, charges, handover codes, '
    'support issues and receipts, and when. Rows are never changed; only user_id is cleared when '
    'the user is deleted. Never holds passwords, OTP or handover codes, tokens, card numbers or '
    'UPI ids.';
