-- NMC Commercial Shop E-Auction Portal
-- Initial Master Seed Data: 6 NMC Administrative Divisions & 5 RBAC Roles

BEGIN;

-- 1. NMC Administrative Divisions (6 Wards from BRS)
INSERT INTO ea_divisions (division_name, division_code, is_active)
VALUES
    ('Panchavati',  'PNC', TRUE),
    ('Nashik East', 'NSE', TRUE),
    ('Nashik West', 'NSW', TRUE),
    ('Nashik Road', 'NSR', TRUE),
    ('Satpur',      'STP', TRUE),
    ('CIDCO',       'CID', TRUE)
ON CONFLICT DO NOTHING;

-- 2. NMC Staff & Admin Roles (from Excel Schema & BRS Governance Hierarchy)
INSERT INTO ea_roles (role_name, permissions_json, is_active)
VALUES
    (
        'Super Admin',
        '{"users":["create","read","update","delete"],"divisions":["create","read","update"],"roles":["create","read","update"],"audit_logs":["read"],"system":["health","config"]}'::JSONB,
        TRUE
    ),
    (
        'DMC',
        '{"auctions":["read","approve","publish_dsc","cancel"],"bids":["read"],"allotments":["read","approve","sign_dsc"],"reports":["cbs","mis"],"audit_logs":["read"]}'::JSONB,
        TRUE
    ),
    (
        'Estate Officer',
        '{"shops":["create","read","update"],"auctions":["create","read","update","publish_dsc"],"applications":["read"],"allotments":["create","read"],"reports":["cbs","mis"]}'::JSONB,
        TRUE
    ),
    (
        'Scrutiny Committee',
        '{"applications":["read","scrutinize","approve","reject"],"documents":["read","verify","reject"],"payments":["read"]}'::JSONB,
        TRUE
    ),
    (
        'Accounts Officer',
        '{"payments":["read","reconcile","refund_emd","verify_h1_balance"],"allotments":["read","confirm_payment"],"reports":["escrow","settlement"]}'::JSONB,
        TRUE
    )
ON CONFLICT DO NOTHING;

COMMIT;

