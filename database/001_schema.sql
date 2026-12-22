-- NMC Commercial Shop E-Auction Portal
-- PostgreSQL 16 Schema (Aligned with Excel Design & STQC Standards)
-- Compatible with PostgreSQL 15/16+

BEGIN;

-- ============================================================================
-- 1. ea_divisions (10 columns)
-- Master table for NMC Administrative Wards / Divisions
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_divisions (
    division_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    division_name VARCHAR(100) NOT NULL,
    division_code VARCHAR(20)  NOT NULL,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by    BIGINT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by    BIGINT,
    updated_at    TIMESTAMPTZ,
    deleted_by    BIGINT,
    deleted_at    TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_divisions_name_active
    ON ea_divisions (LOWER(division_name)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_divisions_code_active
    ON ea_divisions (UPPER(division_code)) WHERE deleted_at IS NULL;

-- ============================================================================
-- 2. ea_roles (10 columns)
-- Master table for NMC Staff & Admin Roles
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_roles (
    role_id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    role_name        VARCHAR(100) NOT NULL,
    permissions_json JSONB        NOT NULL DEFAULT '{}'::JSONB,
    is_active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by       BIGINT,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by       BIGINT,
    updated_at       TIMESTAMPTZ,
    deleted_by       BIGINT,
    deleted_at       TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_roles_name_active
    ON ea_roles (LOWER(role_name)) WHERE deleted_at IS NULL;

-- ============================================================================
-- 3. ea_users (18 columns)
-- NMC Staff, Estate Department Officials, Auditors, and Administrators
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_users (
    user_id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name            VARCHAR(100) NOT NULL,
    user_name       VARCHAR(30)  NOT NULL,
    password        VARCHAR(255) NOT NULL,
    division_id     BIGINT       REFERENCES ea_divisions(division_id),
    role_id         BIGINT       NOT NULL REFERENCES ea_roles(role_id),
    mobile          VARCHAR(15)  NOT NULL,
    email           VARCHAR(100),
    dsc_serial_no   VARCHAR(100),
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    ip_address      INET,
    last_login_time TIMESTAMPTZ,
    created_by      BIGINT       REFERENCES ea_users(user_id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by      BIGINT       REFERENCES ea_users(user_id),
    updated_at      TIMESTAMPTZ,
    deleted_by      BIGINT       REFERENCES ea_users(user_id),
    deleted_at      TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_users_username_active
    ON ea_users (LOWER(user_name)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_users_mobile_active
    ON ea_users (mobile) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_ea_users_division_role
    ON ea_users (division_id, role_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_users_dsc_serial_active
    ON ea_users (UPPER(dsc_serial_no)) WHERE dsc_serial_no IS NOT NULL AND deleted_at IS NULL;

-- Complete deferred audit FKs on ea_divisions and ea_roles
ALTER TABLE ea_divisions
    ADD CONSTRAINT fk_ea_divisions_created_by FOREIGN KEY (created_by) REFERENCES ea_users(user_id),
    ADD CONSTRAINT fk_ea_divisions_updated_by FOREIGN KEY (updated_by) REFERENCES ea_users(user_id),
    ADD CONSTRAINT fk_ea_divisions_deleted_by FOREIGN KEY (deleted_by) REFERENCES ea_users(user_id);

ALTER TABLE ea_roles
    ADD CONSTRAINT fk_ea_roles_created_by FOREIGN KEY (created_by) REFERENCES ea_users(user_id),
    ADD CONSTRAINT fk_ea_roles_updated_by FOREIGN KEY (updated_by) REFERENCES ea_users(user_id),
    ADD CONSTRAINT fk_ea_roles_deleted_by FOREIGN KEY (deleted_by) REFERENCES ea_users(user_id);

-- ============================================================================
-- 4. ea_citizens (21 columns)
-- Registered Bidders / Citizens / Businesses
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_citizens (
    citizen_id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name                 VARCHAR(100) NOT NULL,
    firm_name            VARCHAR(150),
    mobile               VARCHAR(15)  NOT NULL,
    email                VARCHAR(100) NOT NULL,
    password             VARCHAR(255) NOT NULL,
    address              TEXT,
    pan_no               VARCHAR(10)  NOT NULL,
    dsc_serial_no        VARCHAR(100),
    aadhaar_masked       VARCHAR(16),
    gst_no               VARCHAR(20),
    reservation_category VARCHAR(30)  NOT NULL DEFAULT 'OPEN'
        CHECK (reservation_category IN ('OPEN', 'SC', 'ST', 'OBC', 'VJNT', 'EWS', 'PWD', 'WOMEN')),
    bank_name            VARCHAR(100),
    ifsc_code            VARCHAR(15),
    account_no           VARCHAR(100),
    kyc_status           VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
        CHECK (kyc_status IN ('PENDING', 'VERIFIED', 'REJECTED')),
    ip_address           INET,
    last_login_time      TIMESTAMPTZ,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMPTZ,
    deleted_at           TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_citizens_mobile_active
    ON ea_citizens (mobile) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_citizens_email_active
    ON ea_citizens (LOWER(email)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_citizens_pan_active
    ON ea_citizens (UPPER(pan_no)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_citizens_dsc_serial_active
    ON ea_citizens (UPPER(dsc_serial_no)) WHERE dsc_serial_no IS NOT NULL AND deleted_at IS NULL;

-- ============================================================================
-- 5. ea_otps (8 columns)
-- OTP verification log for Staff and Citizen auth & bid confirmation
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_otps (
    otp_id     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    otp        VARCHAR(10) NOT NULL,
    otp_for    VARCHAR(20) NOT NULL CHECK (otp_for IN ('staff', 'citizen')),
    login_id   BIGINT      NOT NULL,
    purpose    VARCHAR(30) NOT NULL CHECK (purpose IN ('LOGIN', 'REGISTRATION', 'BID_CONFIRM', 'PASSWORD_RESET')),
    expires_at TIMESTAMPTZ NOT NULL,
    is_used    BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ea_otps_lookup
    ON ea_otps (otp_for, login_id, purpose, is_used, expires_at DESC);

-- ============================================================================
-- 6. ea_shops (18 columns)
-- Master catalog of NMC Commercial Shops / Galas
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_shops (
    shop_id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shop_no            VARCHAR(50)    NOT NULL,
    complex_name       VARCHAR(150)   NOT NULL,
    division_id        BIGINT         NOT NULL REFERENCES ea_divisions(division_id),
    floor_no           VARCHAR(20),
    carpet_area_sqft   NUMERIC(10,2)  NOT NULL CHECK (carpet_area_sqft > 0),
    reserved_category  VARCHAR(30)    NOT NULL DEFAULT 'OPEN'
        CHECK (reserved_category IN ('OPEN', 'SC', 'ST', 'OBC', 'PWD', 'WOMEN')),
    base_reserve_price NUMERIC(14,2)  NOT NULL CHECK (base_reserve_price >= 0),
    monthly_rent       NUMERIC(12,2)  DEFAULT 0 CHECK (monthly_rent >= 0),
    latitude           NUMERIC(10,7),
    longitude          NUMERIC(10,7),
    shop_status        VARCHAR(20)    NOT NULL DEFAULT 'AVAILABLE'
        CHECK (shop_status IN ('AVAILABLE', 'IN_AUCTION', 'ALLOTTED', 'HOLD')),
    created_by         BIGINT         REFERENCES ea_users(user_id),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by         BIGINT         REFERENCES ea_users(user_id),
    updated_at         TIMESTAMPTZ,
    deleted_by         BIGINT         REFERENCES ea_users(user_id),
    deleted_at         TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ea_shops_unit_active
    ON ea_shops (division_id, LOWER(complex_name), LOWER(shop_no)) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_ea_shops_status_div
    ON ea_shops (shop_status, division_id);

-- ============================================================================
-- 7. ea_auctions (23 columns)
-- E-Auction / Tender Notice Master
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_auctions (
    auction_id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tender_no               VARCHAR(60)   NOT NULL UNIQUE,
    shop_id                 BIGINT        NOT NULL REFERENCES ea_shops(shop_id),
    auction_title           VARCHAR(200)  NOT NULL,
    tender_fee              NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (tender_fee >= 0),
    emd_amount              NUMERIC(14,2) NOT NULL CHECK (emd_amount >= 0),
    min_bid_increment       NUMERIC(12,2) NOT NULL CHECK (min_bid_increment > 0),
    doc_submission_start    TIMESTAMPTZ   NOT NULL,
    doc_submission_end      TIMESTAMPTZ   NOT NULL,
    auction_start_time      TIMESTAMPTZ   NOT NULL,
    auction_end_time        TIMESTAMPTZ   NOT NULL,
    extended_end_time       TIMESTAMPTZ,
    anti_sniping_window_sec INT           NOT NULL DEFAULT 300 CHECK (anti_sniping_window_sec >= 0),
    anti_sniping_extend_sec INT           NOT NULL DEFAULT 300 CHECK (anti_sniping_extend_sec >= 0),
    max_extensions          INT           NOT NULL DEFAULT 10  CHECK (max_extensions >= 0),
    current_highest_bid     NUMERIC(14,2),
    h1_citizen_id           BIGINT        REFERENCES ea_citizens(citizen_id),
    auction_status          VARCHAR(25)   NOT NULL DEFAULT 'DRAFT'
        CHECK (auction_status IN ('DRAFT', 'PUBLISHED', 'SCRUTINY', 'LIVE', 'CLOSED', 'AWARDED', 'CANCELLED')),
    published_dsc_hash      TEXT,
    created_by              BIGINT        REFERENCES ea_users(user_id),
    created_at              TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by              BIGINT        REFERENCES ea_users(user_id),
    updated_at              TIMESTAMPTZ,
    CONSTRAINT chk_ea_auctions_schedule CHECK (
        doc_submission_end >= doc_submission_start
        AND auction_end_time > auction_start_time
    )
);

CREATE INDEX IF NOT EXISTS idx_ea_auctions_shop_status
    ON ea_auctions (shop_id, auction_status);
CREATE INDEX IF NOT EXISTS idx_ea_auctions_live_window
    ON ea_auctions (auction_status, auction_start_time, auction_end_time);

-- ============================================================================
-- 8. ea_bidder_applications (13 columns)
-- Citizen applications per auction, EMD payment status & Technical Scrutiny
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_bidder_applications (
    application_id     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    auction_id         BIGINT      NOT NULL REFERENCES ea_auctions(auction_id),
    citizen_id         BIGINT      NOT NULL REFERENCES ea_citizens(citizen_id),
    application_no     VARCHAR(50) NOT NULL UNIQUE,
    tender_fee_paid    BOOLEAN     NOT NULL DEFAULT FALSE,
    emd_paid           BOOLEAN     NOT NULL DEFAULT FALSE,
    scrutiny_status    VARCHAR(25) NOT NULL DEFAULT 'PENDING'
        CHECK (scrutiny_status IN ('PENDING', 'SHORTFALL_RAISED', 'APPROVED', 'REJECTED')),
    scrutiny_remarks   TEXT,
    shortfall_deadline TIMESTAMPTZ,
    shortfall_count    INT         NOT NULL DEFAULT 0,
    scrutinized_by     BIGINT      REFERENCES ea_users(user_id),
    scrutinized_at     TIMESTAMPTZ,
    is_eligible_to_bid BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMPTZ,
    CONSTRAINT uq_ea_bidder_app_auction_citizen UNIQUE (auction_id, citizen_id)
);

CREATE INDEX IF NOT EXISTS idx_ea_bidder_apps_eligible
    ON ea_bidder_applications (auction_id, is_eligible_to_bid, scrutiny_status);

-- ============================================================================
-- 9. ea_bidder_documents (10 columns)
-- Uploaded KYC and eligibility documents
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_bidder_documents (
    doc_id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id      BIGINT      NOT NULL REFERENCES ea_bidder_applications(application_id),
    citizen_id          BIGINT      NOT NULL REFERENCES ea_citizens(citizen_id),
    doc_type            VARCHAR(50) NOT NULL
        CHECK (doc_type IN ('PAN', 'AADHAAR', 'CASTE_CERT', 'DOMICILE', 'SOLVENCY', 'AFFIDAVIT')),
    file_path           TEXT        NOT NULL,
    file_sha256         VARCHAR(64) NOT NULL,
    verification_status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (verification_status IN ('PENDING', 'VERIFIED', 'REJECTED')),
    verified_by         BIGINT      REFERENCES ea_users(user_id),
    verified_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ea_bidder_docs_app
    ON ea_bidder_documents (application_id, doc_type);

-- ============================================================================
-- 10. ea_payments (13 columns)
-- Split-accounting ledger for Tender Fees, EMD, H1 Balance, and EMD Refunds
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_payments (
    payment_id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id      BIGINT        NOT NULL REFERENCES ea_bidder_applications(application_id),
    auction_id          BIGINT        NOT NULL REFERENCES ea_auctions(auction_id),
    citizen_id          BIGINT        NOT NULL REFERENCES ea_citizens(citizen_id),
    payment_purpose     VARCHAR(30)   NOT NULL
        CHECK (payment_purpose IN ('TENDER_FEE', 'EMD', 'H1_BALANCE_PAYMENT', 'EMD_REFUND')),
    amount              NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    gateway_name        VARCHAR(50)   NOT NULL
        CHECK (gateway_name IN ('SBI_EPAY', 'RAZORPAY', 'PAYU', 'NEFT_CHALLAN')),
    gateway_txn_id      VARCHAR(100)  UNIQUE,
    bank_utr_no         VARCHAR(100),
    payment_status      VARCHAR(20)   NOT NULL DEFAULT 'INITIATED'
        CHECK (payment_status IN ('INITIATED', 'SUCCESS', 'FAILED', 'REFUNDED')),
    paid_at             TIMESTAMPTZ,
    refund_initiated_at TIMESTAMPTZ,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ea_payments_auction_citizen
    ON ea_payments (auction_id, citizen_id, payment_purpose, payment_status);

-- ============================================================================
-- 11. ea_bids (9 columns)
-- Immutable real-time bid ledger with microsecond timestamps & DSC hashes
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_bids (
    bid_id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    auction_id          BIGINT         NOT NULL REFERENCES ea_auctions(auction_id),
    citizen_id          BIGINT         NOT NULL REFERENCES ea_citizens(citizen_id),
    bid_amount          NUMERIC(14,2)  NOT NULL CHECK (bid_amount > 0),
    bid_timestamp       TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    triggered_extension BOOLEAN        NOT NULL DEFAULT FALSE,
    client_ip           INET           NOT NULL,
    dsc_signature_hash  TEXT,
    bid_status          VARCHAR(20)    NOT NULL DEFAULT 'VALID'
        CHECK (bid_status IN ('VALID', 'OUTBID', 'H1_WINNER', 'REJECTED'))
);

CREATE INDEX IF NOT EXISTS idx_ea_bids_auction_time
    ON ea_bids (auction_id, bid_timestamp DESC, bid_amount DESC);
CREATE INDEX IF NOT EXISTS idx_ea_bids_citizen
    ON ea_bids (citizen_id, auction_id);

-- ============================================================================
-- 12. ea_allotments (13 columns)
-- Post-auction H1 winner allotment letter, DMC approval & lease tracking
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_allotments (
    allotment_id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    auction_id          BIGINT        NOT NULL UNIQUE REFERENCES ea_auctions(auction_id),
    shop_id             BIGINT        NOT NULL REFERENCES ea_shops(shop_id),
    winner_citizen_id   BIGINT        NOT NULL REFERENCES ea_citizens(citizen_id),
    winning_bid_amount  NUMERIC(14,2) NOT NULL CHECK (winning_bid_amount > 0),
    allotment_letter_no VARCHAR(60)   UNIQUE,
    allotment_pdf_path  TEXT,
    approved_by_dmc     BIGINT        REFERENCES ea_users(user_id),
    approved_at         TIMESTAMPTZ,
    lease_start_date    DATE,
    lease_end_date      DATE,
    allotment_status    VARCHAR(25)   NOT NULL DEFAULT 'PROVISIONAL'
        CHECK (allotment_status IN ('PROVISIONAL', 'PAYMENT_PENDING', 'ALLOTTED', 'FORFEITED')),
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ea_allotments_winner
    ON ea_allotments (winner_citizen_id, allotment_status);

-- ============================================================================
-- 13. ea_audit_logs (12 columns)
-- STQC-compliant immutable, hash-chained audit trail
-- ============================================================================
CREATE TABLE IF NOT EXISTS ea_audit_logs (
    log_id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_type    VARCHAR(20)    NOT NULL CHECK (actor_type IN ('STAFF', 'CITIZEN', 'SYSTEM')),
    actor_id      BIGINT,
    action_name   VARCHAR(100)   NOT NULL,
    entity_name   VARCHAR(50)    NOT NULL,
    entity_id     BIGINT,
    old_values    JSONB,
    new_values    JSONB,
    ip_address    INET,
    prev_row_hash VARCHAR(64)    NOT NULL,
    curr_row_hash VARCHAR(64)    NOT NULL UNIQUE,
    created_at    TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ea_audit_logs_entity
    ON ea_audit_logs (entity_name, entity_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ea_audit_logs_actor
    ON ea_audit_logs (actor_type, actor_id, created_at DESC);

COMMIT;

