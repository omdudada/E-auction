-- NMC E-Auction: Allow PASSWORD_RESET purpose in ea_otps
BEGIN;

ALTER TABLE ea_otps
    DROP CONSTRAINT IF EXISTS ea_otps_purpose_check;

ALTER TABLE ea_otps
    ADD CONSTRAINT ea_otps_purpose_check
    CHECK (purpose IN ('LOGIN', 'REGISTRATION', 'BID_CONFIRM', 'PASSWORD_RESET'));

COMMIT;
