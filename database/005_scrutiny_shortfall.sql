-- Support BRS 3.4 Scrutiny Clarification / Shortfall Window (24-48h re-upload)
BEGIN;

ALTER TABLE ea_bidder_applications
    DROP CONSTRAINT IF EXISTS ea_bidder_applications_scrutiny_status_check;

ALTER TABLE ea_bidder_applications
    ADD CONSTRAINT ea_bidder_applications_scrutiny_status_check
    CHECK (scrutiny_status IN ('PENDING', 'SHORTFALL_RAISED', 'APPROVED', 'REJECTED'));

ALTER TABLE ea_bidder_applications
    ADD COLUMN IF NOT EXISTS shortfall_deadline TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS shortfall_count INT NOT NULL DEFAULT 0;

COMMIT;
