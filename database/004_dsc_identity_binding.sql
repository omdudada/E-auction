-- Persist one registered Class-3 DSC serial per active bidder profile.
BEGIN;

ALTER TABLE ea_citizens
    ADD COLUMN IF NOT EXISTS dsc_serial_no VARCHAR(100);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_citizens_dsc_serial_active
    ON ea_citizens (UPPER(dsc_serial_no))
    WHERE dsc_serial_no IS NOT NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_users_dsc_serial_active
    ON ea_users (UPPER(dsc_serial_no))
    WHERE dsc_serial_no IS NOT NULL AND deleted_at IS NULL;

COMMIT;
