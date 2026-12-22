-- NMC Commercial Shop E-Auction Portal
-- STQC WORM Immutability Triggers & Least-Privilege Application DB Role

BEGIN;

-- 1. Defense-in-depth WORM trigger preventing UPDATE/DELETE/TRUNCATE on ea_audit_logs and ea_bids
CREATE OR REPLACE FUNCTION ea_prevent_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'STQC WORM Violation: % operations are strictly prohibited on immutable table %',
        TG_OP, TG_TABLE_NAME
        USING ERRCODE = '42501';
END;
$$;

DROP TRIGGER IF EXISTS trg_worm_ea_audit_logs ON ea_audit_logs;
CREATE TRIGGER trg_worm_ea_audit_logs
    BEFORE UPDATE OR DELETE ON ea_audit_logs
    FOR EACH ROW
    EXECUTE FUNCTION ea_prevent_mutation();

DROP TRIGGER IF EXISTS trg_worm_ea_audit_logs_truncate ON ea_audit_logs;
CREATE TRIGGER trg_worm_ea_audit_logs_truncate
    BEFORE TRUNCATE ON ea_audit_logs
    FOR EACH STATEMENT
    EXECUTE FUNCTION ea_prevent_mutation();

DROP TRIGGER IF EXISTS trg_worm_ea_bids ON ea_bids;
CREATE TRIGGER trg_worm_ea_bids
    BEFORE UPDATE OR DELETE ON ea_bids
    FOR EACH ROW
    EXECUTE FUNCTION ea_prevent_mutation();

DROP TRIGGER IF EXISTS trg_worm_ea_bids_truncate ON ea_bids;
CREATE TRIGGER trg_worm_ea_bids_truncate
    BEFORE TRUNCATE ON ea_bids
    FOR EACH STATEMENT
    EXECUTE FUNCTION ea_prevent_mutation();

-- 2. Least-privilege application role (dev password should be rotated in staging/prod)
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ea_app_user') THEN
        CREATE ROLE ea_app_user LOGIN PASSWORD 'ea_app_dev_password';
    END IF;
END
$$;

GRANT CONNECT ON DATABASE nmc_eauction TO ea_app_user;
GRANT USAGE ON SCHEMA public TO ea_app_user;

-- Standard operational tables: SELECT, INSERT, UPDATE, DELETE
GRANT SELECT, INSERT, UPDATE, DELETE ON
    ea_divisions,
    ea_roles,
    ea_users,
    ea_citizens,
    ea_otps,
    ea_shops,
    ea_auctions,
    ea_bidder_applications,
    ea_bidder_documents,
    ea_payments,
    ea_allotments
TO ea_app_user;

-- STQC Append-only tables: strictly SELECT and INSERT only (no UPDATE/DELETE/TRUNCATE)
REVOKE ALL ON ea_bids, ea_audit_logs FROM ea_app_user;
GRANT SELECT, INSERT ON ea_bids, ea_audit_logs TO ea_app_user;

-- Grant identity sequence usage for inserts
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ea_app_user;

COMMIT;

