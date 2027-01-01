-- What a student agreed to at sign-up (design D-B1, step 3 of 3). Written for PostgreSQL 16 and
-- newer. Never change this file once it is on develop: add a new V<n>__... file instead.

ALTER TABLE users
    ADD COLUMN terms_accepted_at timestamptz,
    ADD COLUMN whatsapp_updates  boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT users_terms_accepted_at_check
        CHECK (terms_accepted_at IS NULL OR terms_accepted_at >= created_at);

COMMENT ON COLUMN users.terms_accepted_at IS
    'When the person agreed to the Terms of Use and the Privacy Policy, at sign-up. NULL for an '
    'account that was not made by signing up, such as a staff account.';
COMMENT ON COLUMN users.whatsapp_updates IS
    'Whether the person wants booking updates (pick-up, storage, delivery) on WhatsApp. Off unless '
    'they ticked the box.';
