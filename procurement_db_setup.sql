-- =====================================================================
-- procurement_db_setup.sql
-- University Procurement Management System
-- Authentication and permission-based access control for a new database.
-- Audit tables (filled by database triggers) capture users, user_permissions,
-- and the procurement workflow's requests, line items, and timeline comments.
--                                                       PostgreSQL 14+
--
-- NAMING CONVENTIONS (chosen to work with Spring Boot / Spring Data JPA):
--   * snake_case table and column names; Spring Boot's default naming
--     strategy maps userId <-> user_id, fullName <-> full_name, etc.
--   * plural table names (users, roles, ...); "user" is a reserved word in
--     PostgreSQL, so entities use @Table(name = "users") etc.
--   * every foreign key column ends with _id (department_id, granted_by_id),
--     so Spring Data derived queries such as findByGrantedById work.
--   * boolean columns have no "is_" prefix (active, success).
--   * primary key: id bigint identity -> @GeneratedValue(strategy = IDENTITY).
--   * enum-like columns are varchar with a CHECK -> @Enumerated(EnumType.STRING).
--   * timestamps are timestamptz -> Instant or OffsetDateTime.
--   * optimistic locking column: users.version -> @Version.
--   * audit tables live in the "audit" schema -> @Table(schema = "audit").
--
-- HOW TO RUN (everyone on the team does the same):
--
--     psql -U postgres -f procurement_db_setup.sql
--
-- psql is needed because the script uses \gexec and \connect.
-- If you use pgAdmin or DBeaver instead:
--   1. Run PART 1 (role + database) by hand, as a superuser.
--   2. Connect to the new database "procurement_dev".
--   3. Run PART 2 (everything below the \connect line) as a superuser.
--
-- The Spring Boot app connects as procurement_app, never as postgres.
--
-- TO START FROM SCRATCH (deletes ALL data in that database):
--     DROP DATABASE IF EXISTS procurement_dev;
-- and run this script again.
-- =====================================================================


-- =====================================================================
-- PART 1: role and database
-- =====================================================================

-- Application role (data rights only; it cannot change the schema).
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'procurement_app') THEN
        CREATE ROLE procurement_app LOGIN PASSWORD 'procurement_dev_pw';   -- change if you like
    END IF;
END $$;

-- Create the database only if it does not exist yet.
SELECT 'CREATE DATABASE procurement_dev'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'procurement_dev')
\gexec

REVOKE ALL ON DATABASE procurement_dev FROM PUBLIC;
GRANT CONNECT ON DATABASE procurement_dev TO procurement_app;

\connect procurement_dev


-- =====================================================================
-- PART 2: schema (run inside procurement_dev)
-- =====================================================================

CREATE SCHEMA IF NOT EXISTS audit;

-- ---------------------------------------------------------------------
-- 1. Helper functions
-- ---------------------------------------------------------------------

CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END $$;

-- The application sets these once per transaction so the triggers know
-- WHO made the change:
--   SELECT set_config('app.current_user_id', '42', true);
--   SELECT set_config('app.client_ip', '10.0.0.5', true);
CREATE OR REPLACE FUNCTION audit.current_actor() RETURNS bigint
LANGUAGE sql STABLE AS
$$ SELECT NULLIF(current_setting('app.current_user_id', true), '')::bigint $$;

CREATE OR REPLACE FUNCTION audit.current_client_ip() RETURNS text
LANGUAGE sql STABLE AS
$$ SELECT NULLIF(current_setting('app.client_ip', true), '') $$;

-- ---------------------------------------------------------------------
-- 2. Reference tables (maintained by the DB administrator, not by app users)
--    The application role gets read-only access to these.
-- ---------------------------------------------------------------------

CREATE TABLE departments (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        varchar(20)  NOT NULL UNIQUE,          -- e.g. CS (used in reference numbers)
    name        varchar(150) NOT NULL,
    faculty     varchar(150),
    active      boolean      NOT NULL DEFAULT true,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now()
);

-- A role is NOT assigned to users. It is only a named, ready-made set of
-- permissions (see role_permissions) that the screen uses to pre-select
-- permissions when an administrator creates a user.
CREATE TABLE roles (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code         varchar(50)  NOT NULL UNIQUE,          -- e.g. PROCUREMENT_OFFICER
    name         varchar(100) NOT NULL,
    description  varchar(500),
    active       boolean      NOT NULL DEFAULT true,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE permissions (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code         varchar(80)  NOT NULL UNIQUE,          -- e.g. USER_CREATE
    module       varchar(50)  NOT NULL,                 -- e.g. auth, request, quotation
    description  varchar(300)
);

-- The permission set that belongs to each role (a template, nothing more).
-- JPA: @ManyToMany on Role with @JoinTable(name = "role_permissions").
CREATE TABLE role_permissions (
    role_id        bigint NOT NULL REFERENCES roles(id),
    permission_id  bigint NOT NULL REFERENCES permissions(id),
    PRIMARY KEY (role_id, permission_id)
);

-- ---------------------------------------------------------------------
-- 3. Users and their permissions
-- ---------------------------------------------------------------------

-- Accounts are created by the System Administrator, who never sees or
-- chooses a password. The user gets a one-time setup link (or a temporary
-- password) by email.
CREATE TABLE users (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email                 varchar(255) NOT NULL,                 -- institutional email = username
    password_hash         varchar(255),                          -- NULL until the user completes setup
    password_expires_at   timestamptz,                           -- set only for a temporary password
    full_name             varchar(150) NOT NULL,
    employee_no           varchar(50)  NOT NULL UNIQUE,          -- university staff ID
    designation           varchar(100),
    department_id         bigint REFERENCES departments(id),
    role_id               bigint REFERENCES roles(id),
    phone                 varchar(30),
    status                varchar(25)  NOT NULL DEFAULT 'VERIFIED',
    status_reason         varchar(500),                          -- reason for suspend / deactivate
    verified_by_id        bigint REFERENCES users(id),           -- the admin who created the account
    verified_at           timestamptz,
    failed_login_count    int          NOT NULL DEFAULT 0,
    locked_until          timestamptz,
    last_login_at         timestamptz,
    password_changed_at   timestamptz,
    must_change_password  boolean      NOT NULL DEFAULT true,    -- true until the user sets / changes the password
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    version               bigint       NOT NULL DEFAULT 0,       -- JPA @Version
    CONSTRAINT chk_users_status CHECK (status IN
        ('PENDING_VERIFICATION','VERIFIED','REJECTED','SUSPENDED','DEACTIVATED')),
    CONSTRAINT chk_users_verifier_not_self CHECK (verified_by_id IS NULL OR verified_by_id <> id),
    CONSTRAINT chk_users_password_or_setup_pending
        CHECK (password_hash IS NOT NULL OR must_change_password = true)
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));
CREATE INDEX ix_users_department ON users (department_id);
CREATE INDEX ix_users_role ON users (role_id);
CREATE INDEX ix_users_status ON users (status);

COMMENT ON COLUMN users.password_hash IS
    'NULL until the user completes account setup. Login is refused while NULL.';
COMMENT ON COLUMN users.password_expires_at IS
    'Set only for a temporary password. NULL for a user-chosen password.';

-- The permissions a user actually holds. This is the table the application
-- checks. Rows can be added and removed one by one; removed rows stay
-- visible in audit.user_permissions_aud.
CREATE TABLE user_permissions (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         bigint NOT NULL REFERENCES users(id),
    permission_id   bigint NOT NULL REFERENCES permissions(id),
    granted_by_id   bigint REFERENCES users(id),         -- NULL = system / bootstrap script
    granted_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_user_permissions UNIQUE (user_id, permission_id),
    CONSTRAINT chk_user_permissions_not_self CHECK (granted_by_id IS NULL OR granted_by_id <> user_id)
);
CREATE INDEX ix_user_permissions_user ON user_permissions (user_id);

-- ---------------------------------------------------------------------
-- 4. Security tables (logs / short-lived data, so not trigger-audited)
-- ---------------------------------------------------------------------

-- Setup links and password-reset links. Only a hash of the token is stored.
CREATE TABLE user_tokens (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id        bigint NOT NULL REFERENCES users(id),
    token_type     varchar(25) NOT NULL,
    token_hash     varchar(64) NOT NULL UNIQUE,         -- SHA-256 hex of the raw token
    expires_at     timestamptz NOT NULL,
    used_at        timestamptz,
    revoked_at     timestamptz,                         -- replaced by a newer token
    created_by_id  bigint REFERENCES users(id),         -- admin who triggered it; NULL = the user / system
    created_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT chk_user_tokens_type CHECK (token_type IN
        ('ACCOUNT_SETUP','PASSWORD_RESET','EMAIL_VERIFICATION'))
);
-- At most one usable token per user and type. The application sets
-- revoked_at on the old token before it creates a new one.
CREATE UNIQUE INDEX ux_user_tokens_active
    ON user_tokens (user_id, token_type)
    WHERE used_at IS NULL AND revoked_at IS NULL;
CREATE INDEX ix_user_tokens_expires ON user_tokens (expires_at);

CREATE TABLE refresh_tokens (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     bigint NOT NULL REFERENCES users(id),
    token_hash  varchar(64) NOT NULL UNIQUE,
    issued_at   timestamptz NOT NULL DEFAULT now(),
    expires_at  timestamptz NOT NULL,
    revoked_at  timestamptz,
    ip_address  varchar(45),
    user_agent  varchar(300)
);
CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE login_history (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id          bigint REFERENCES users(id),       -- NULL when the email is unknown
    email_attempted  varchar(255) NOT NULL,
    success          boolean NOT NULL,
    failure_reason   varchar(50),
    ip_address       varchar(45),
    user_agent       varchar(300),
    attempted_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_login_history_user ON login_history (user_id, attempted_at DESC);

-- updated_at maintenance
CREATE TRIGGER trg_departments_updated_at BEFORE UPDATE ON departments
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_users_updated_at BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_roles_updated_at BEFORE UPDATE ON roles
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE suppliers (
    id               BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    company_name     VARCHAR(200) NOT NULL,
    business_reg_no  VARCHAR(60)  NOT NULL,
    category         VARCHAR(100) NOT NULL,
    contact_person   VARCHAR(150),
    email            VARCHAR(255),
    phone            VARCHAR(30),
    address          TEXT,
    is_active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by       BIGINT       REFERENCES users(id) ON DELETE SET NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version          BIGINT       NOT NULL DEFAULT 0
);

-- Prevent duplicate business registration numbers (case-insensitive)
CREATE UNIQUE INDEX uq_suppliers_business_reg_no
    ON suppliers (LOWER(business_reg_no));

-- Helpful indexes for filtering/search
CREATE INDEX idx_suppliers_category ON suppliers (category);
CREATE INDEX idx_suppliers_active   ON suppliers (is_active);
CREATE INDEX idx_suppliers_company  ON suppliers (LOWER(company_name));

-- ---------------------------------------------------------------------
-- 5. Procurement workflow (Phases 1 and 2)
-- ---------------------------------------------------------------------

CREATE TABLE procurement_requests (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reference        varchar(20) NOT NULL UNIQUE,
    title            varchar(200) NOT NULL,
    department_id    bigint NOT NULL REFERENCES departments(id),
    requester_id     bigint NOT NULL REFERENCES users(id),
    phase            smallint NOT NULL DEFAULT 2 CHECK (phase BETWEEN 1 AND 6),
    status           varchar(50) NOT NULL,
    estimated_total  numeric(14,2) NOT NULL DEFAULT 0 CHECK (estimated_total >= 0),
    budget_code      varchar(100),
    budget_available boolean NOT NULL DEFAULT false,
    justification    text NOT NULL,
    deadline         date,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    version          bigint NOT NULL DEFAULT 0
);
CREATE INDEX ix_procurement_requests_department ON procurement_requests (department_id);
CREATE INDEX ix_procurement_requests_requester ON procurement_requests (requester_id);
CREATE INDEX ix_procurement_requests_phase ON procurement_requests (phase);
CREATE INDEX ix_procurement_requests_status ON procurement_requests (status);

CREATE TABLE procurement_request_items (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id            bigint NOT NULL REFERENCES procurement_requests(id),
    description           varchar(500) NOT NULL,
    quantity              numeric(14,3) NOT NULL CHECK (quantity > 0),
    unit                  varchar(50) NOT NULL,
    estimated_unit_price  numeric(14,2) NOT NULL CHECK (estimated_unit_price > 0),
    specifications        text NOT NULL
);
CREATE INDEX ix_procurement_request_items_request ON procurement_request_items (request_id);

CREATE TABLE workflow_comments (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id  bigint NOT NULL REFERENCES procurement_requests(id),
    author_id   bigint NOT NULL REFERENCES users(id),
    author_name varchar(150) NOT NULL,
    author_role varchar(100) NOT NULL,
    message     text NOT NULL,
    type        varchar(20) NOT NULL CHECK (type IN ('COMMENT', 'SYSTEM', 'TECHNICAL')),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_workflow_comments_request ON workflow_comments (request_id, created_at DESC, id DESC);

CREATE TRIGGER trg_procurement_requests_updated_at BEFORE UPDATE ON procurement_requests
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- ---------------------------------------------------------------------
-- 6. Audit tables (audit schema)
--    Each row is a full snapshot AFTER the change (BEFORE for deletes).
--    To see what changed, compare a row with the previous snapshot of the
--    same id. No foreign keys or unique constraints: audit rows must
--    survive anything that happens to the source rows.
--    (operation and db_user are varchar so that Hibernate's schema
--    validation accepts them for String fields.)
-- ---------------------------------------------------------------------

CREATE TABLE audit.users_aud (
    audit_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation   varchar(1)  NOT NULL CHECK (operation IN ('I','U','D')),
    changed_at  timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by  bigint,                                   -- app user id (NULL = system / script)
    client_ip   varchar(45),
    db_user     varchar(63) NOT NULL DEFAULT session_user,
    txid        bigint      NOT NULL DEFAULT txid_current(),
    -- snapshot: password_hash is deliberately NOT copied
    id                   bigint NOT NULL,
    email                varchar(255),
    full_name            varchar(150),
    employee_no          varchar(50),
    designation          varchar(100),
    department_id        bigint,
    role_id              bigint,
    phone                varchar(30),
    status               varchar(25),
    status_reason        varchar(500),
    verified_by_id       bigint,
    verified_at          timestamptz,
    password_changed_at  timestamptz,
    must_change_password boolean,
    created_at           timestamptz,
    updated_at           timestamptz
);
CREATE INDEX ix_users_aud_id ON audit.users_aud (id, audit_id);

CREATE TABLE audit.user_permissions_aud (
    audit_id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation      varchar(1)  NOT NULL CHECK (operation IN ('I','U','D')),
    changed_at     timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by     bigint,
    client_ip      varchar(45),
    db_user        varchar(63) NOT NULL DEFAULT session_user,
    txid           bigint      NOT NULL DEFAULT txid_current(),
    id             bigint NOT NULL,
    user_id        bigint,
    permission_id  bigint,
    granted_by_id  bigint,
    granted_at     timestamptz
);
CREATE INDEX ix_user_permissions_aud_id ON audit.user_permissions_aud (id, audit_id);
CREATE INDEX ix_user_permissions_aud_user ON audit.user_permissions_aud (user_id);

CREATE TABLE audit.procurement_requests_aud (
    audit_id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation        varchar(1) NOT NULL CHECK (operation IN ('I','U','D')),
    changed_at       timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by       bigint,
    client_ip        varchar(45),
    db_user          varchar(63) NOT NULL DEFAULT session_user,
    txid             bigint NOT NULL DEFAULT txid_current(),
    id               bigint NOT NULL,
    reference        varchar(20),
    title            varchar(200),
    department_id    bigint,
    requester_id     bigint,
    phase            smallint,
    status           varchar(50),
    estimated_total  numeric(14,2),
    budget_code      varchar(100),
    budget_available boolean,
    justification    text,
    deadline         date,
    created_at       timestamptz,
    updated_at       timestamptz,
    version          bigint
);
CREATE INDEX ix_procurement_requests_aud_id ON audit.procurement_requests_aud (id, audit_id);

CREATE TABLE audit.procurement_request_items_aud (
    audit_id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation              varchar(1) NOT NULL CHECK (operation IN ('I','U','D')),
    changed_at             timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by             bigint,
    client_ip              varchar(45),
    db_user                varchar(63) NOT NULL DEFAULT session_user,
    txid                   bigint NOT NULL DEFAULT txid_current(),
    id                     bigint NOT NULL,
    request_id             bigint,
    description            varchar(500),
    quantity               numeric(14,3),
    unit                   varchar(50),
    estimated_unit_price   numeric(14,2),
    specifications         text
);
CREATE INDEX ix_procurement_request_items_aud_id ON audit.procurement_request_items_aud (id, audit_id);
CREATE INDEX ix_procurement_request_items_aud_request ON audit.procurement_request_items_aud (request_id);

CREATE TABLE audit.workflow_comments_aud (
    audit_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation   varchar(1) NOT NULL CHECK (operation IN ('I','U','D')),
    changed_at  timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by  bigint,
    client_ip   varchar(45),
    db_user     varchar(63) NOT NULL DEFAULT session_user,
    txid        bigint NOT NULL DEFAULT txid_current(),
    id          bigint NOT NULL,
    request_id  bigint,
    author_id   bigint,
    author_name varchar(150),
    author_role varchar(100),
    message     text,
    type        varchar(20),
    created_at  timestamptz
);
CREATE INDEX ix_workflow_comments_aud_id ON audit.workflow_comments_aud (id, audit_id);
CREATE INDEX ix_workflow_comments_aud_request ON audit.workflow_comments_aud (request_id);

-- ---------------------------------------------------------------------
-- 7. Audit trigger functions
--    SECURITY DEFINER: they run with the owner's rights, so the application
--    role never needs INSERT permission on the audit tables.
-- ---------------------------------------------------------------------

CREATE OR REPLACE FUNCTION audit.fn_users_aud() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE
    r    public.users;
    skip text[] := ARRAY['last_login_at','failed_login_count','locked_until',
                         'updated_at','version','password_hash','password_expires_at'];
BEGIN
    -- Ignore updates that only touch login bookkeeping (it is in login_history).
    -- A password change is still audited because password_changed_at changes.
    IF TG_OP = 'UPDATE' AND (to_jsonb(NEW) - skip) = (to_jsonb(OLD) - skip) THEN
        RETURN NULL;
    END IF;
    IF TG_OP = 'DELETE' THEN r := OLD; ELSE r := NEW; END IF;

    INSERT INTO audit.users_aud (
        operation, changed_by, client_ip,
        id, email, full_name, employee_no, designation, department_id, role_id, phone,
        status, status_reason, verified_by_id, verified_at,
        password_changed_at, must_change_password, created_at, updated_at)
    VALUES (
        left(TG_OP, 1), audit.current_actor(), audit.current_client_ip(),
        r.id, r.email, r.full_name, r.employee_no, r.designation, r.department_id, r.role_id, r.phone,
        r.status, r.status_reason, r.verified_by_id, r.verified_at,
        r.password_changed_at, r.must_change_password, r.created_at, r.updated_at);
    RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION audit.fn_user_permissions_aud() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE r public.user_permissions;
BEGIN
    IF TG_OP = 'DELETE' THEN r := OLD; ELSE r := NEW; END IF;

    INSERT INTO audit.user_permissions_aud (
        operation, changed_by, client_ip,
        id, user_id, permission_id, granted_by_id, granted_at)
    VALUES (
        left(TG_OP, 1), audit.current_actor(), audit.current_client_ip(),
        r.id, r.user_id, r.permission_id, r.granted_by_id, r.granted_at);
    RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION audit.fn_procurement_requests_aud() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE r public.procurement_requests;
BEGIN
    IF TG_OP = 'DELETE' THEN r := OLD; ELSE r := NEW; END IF;
    INSERT INTO audit.procurement_requests_aud (
        operation, changed_by, client_ip, id, reference, title, department_id,
        requester_id, phase, status, estimated_total, budget_code, budget_available,
        justification, deadline, created_at, updated_at, version)
    VALUES (
        left(TG_OP, 1), audit.current_actor(), audit.current_client_ip(), r.id,
        r.reference, r.title, r.department_id, r.requester_id, r.phase, r.status,
        r.estimated_total, r.budget_code, r.budget_available, r.justification,
        r.deadline, r.created_at, r.updated_at, r.version);
    RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION audit.fn_procurement_request_items_aud() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE r public.procurement_request_items;
BEGIN
    IF TG_OP = 'DELETE' THEN r := OLD; ELSE r := NEW; END IF;
    INSERT INTO audit.procurement_request_items_aud (
        operation, changed_by, client_ip, id, request_id, description, quantity,
        unit, estimated_unit_price, specifications)
    VALUES (
        left(TG_OP, 1), audit.current_actor(), audit.current_client_ip(), r.id,
        r.request_id, r.description, r.quantity, r.unit, r.estimated_unit_price,
        r.specifications);
    RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION audit.fn_workflow_comments_aud() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE r public.workflow_comments;
BEGIN
    IF TG_OP = 'DELETE' THEN r := OLD; ELSE r := NEW; END IF;
    INSERT INTO audit.workflow_comments_aud (
        operation, changed_by, client_ip, id, request_id, author_id, author_name,
        author_role, message, type, created_at)
    VALUES (
        left(TG_OP, 1), audit.current_actor(), audit.current_client_ip(), r.id,
        r.request_id, r.author_id, r.author_name, r.author_role, r.message, r.type,
        r.created_at);
    RETURN NULL;
END $$;

-- ---------------------------------------------------------------------
-- 8. Attach the audit triggers
-- ---------------------------------------------------------------------

CREATE TRIGGER trg_users_audit AFTER INSERT OR UPDATE OR DELETE ON users
    FOR EACH ROW EXECUTE FUNCTION audit.fn_users_aud();
CREATE TRIGGER trg_user_permissions_audit AFTER INSERT OR UPDATE OR DELETE ON user_permissions
    FOR EACH ROW EXECUTE FUNCTION audit.fn_user_permissions_aud();
CREATE TRIGGER trg_procurement_requests_audit AFTER INSERT OR UPDATE OR DELETE ON procurement_requests
    FOR EACH ROW EXECUTE FUNCTION audit.fn_procurement_requests_aud();
CREATE TRIGGER trg_procurement_request_items_audit AFTER INSERT OR UPDATE OR DELETE ON procurement_request_items
    FOR EACH ROW EXECUTE FUNCTION audit.fn_procurement_request_items_aud();
CREATE TRIGGER trg_workflow_comments_audit AFTER INSERT OR UPDATE OR DELETE ON workflow_comments
    FOR EACH ROW EXECUTE FUNCTION audit.fn_workflow_comments_aud();

-- ---------------------------------------------------------------------
-- 9. Make the audit tables insert-only (second line of defence)
-- ---------------------------------------------------------------------

CREATE OR REPLACE FUNCTION audit.prevent_modification() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit.% is insert-only', TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END $$;

DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'users_aud',
        'user_permissions_aud',
        'procurement_requests_aud',
        'procurement_request_items_aud',
        'workflow_comments_aud'
    ]
    LOOP
        EXECUTE format('CREATE TRIGGER trg_%1$s_immutable BEFORE UPDATE OR DELETE ON audit.%1$I
                         FOR EACH ROW EXECUTE FUNCTION audit.prevent_modification()', t);
        EXECUTE format('CREATE TRIGGER trg_%1$s_no_truncate BEFORE TRUNCATE ON audit.%1$I
                         FOR EACH STATEMENT EXECUTE FUNCTION audit.prevent_modification()', t);
    END LOOP;
END $$;

-- ---------------------------------------------------------------------
-- 10. Privileges for the application role
-- ---------------------------------------------------------------------

GRANT USAGE ON SCHEMA public, audit TO procurement_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO procurement_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO procurement_app;

-- Tables created later (by the same superuser) get the same privileges.
ALTER DEFAULT PRIVILEGES IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO procurement_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO procurement_app;

-- Reference tables are read-only for the application.
REVOKE INSERT, UPDATE, DELETE ON departments, roles, permissions, role_permissions
    FROM procurement_app;

-- Users are deactivated, never hard-deleted.
REVOKE DELETE ON users FROM procurement_app;

-- The login log is insert-only for the application.
REVOKE UPDATE, DELETE ON login_history FROM procurement_app;
REVOKE UPDATE, DELETE ON workflow_comments FROM procurement_app;

-- The application can read audit data but can never write it directly.
-- Rows are written only by the SECURITY DEFINER trigger functions.
GRANT SELECT ON ALL TABLES IN SCHEMA audit TO procurement_app;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON ALL TABLES IN SCHEMA audit FROM procurement_app;


-- =====================================================================
-- 11. SEED DATA: ROLES, PERMISSIONS AND ROLE-PERMISSION TEMPLATES
-- =====================================================================

-- ---------------------------------------------------------------------
-- 10.1 Roles (8 roles)
-- ---------------------------------------------------------------------

INSERT INTO roles (code, name, description) VALUES
(
    'SYSTEM_ADMIN',
    'System Administrator',
    'Manages user accounts and permissions and can participate in all procurement workflow phases.'
),
(
    'PC_CHAIR',
    'Procurement Committee Chair',
    'Reviews requests, records committee decisions, recalls requests, approves price-deviation justifications and gives final decisions.'
),
(
    'SAB',
    'Senior Assistant Bursar',
    'Checks budgets, manages suppliers and RFQs, verifies quotation data and prepares and issues purchase orders.'
),
(
    'MA',
    'Management Assistant',
    'Uploads quotation documents, enters quotation and supplier data, records deliveries and registers assets.'
),
(
    'TECH_EVALUATOR',
    'Technical Evaluator',
    'Performs technical and financial evaluations, prepares evaluation reports, views purchase orders and inspects delivered goods.'
),
(
    'APPLICANT',
    'Applicant (Requester)',
    'Creates procurement requests, reviews quotations for own requests and submits acceptance reports or records order returns.'
),
(
    'HOD',
    'Head of Department',
    'Has read-only access to procurement activities within the relevant department.'
),
(
    'DEAN',
    'Dean',
    'Has read-only access to procurement activities across the relevant faculty.'
)
ON CONFLICT (code) DO NOTHING;


-- ---------------------------------------------------------------------
-- 10.2 Permissions (43 permissions)
-- ---------------------------------------------------------------------

INSERT INTO permissions (code, module, description) VALUES

-- User management and audit
('USER_VIEW', 'auth', 'View users'),
('USER_CREATE', 'auth', 'Create users'),
('USER_UPDATE', 'auth', 'Edit user details'),
('USER_SUSPEND', 'auth', 'Suspend and reactivate users'),
('USER_RESET_CREDENTIALS', 'auth', 'Send account setup or password reset links'),
('PERMISSION_ASSIGN', 'auth', 'Add or remove permissions assigned to users'),
('ROLE_VIEW', 'auth', 'View role templates and available permissions'),
('AUDIT_VIEW', 'audit', 'View audit history'),

-- Requests and budget
('REQUEST_CREATE', 'request', 'Create, edit and submit own requests while in DRAFT status'),
('REQUEST_VIEW_OWN', 'request', 'View own requests and their procurement progress'),
('REQUEST_VIEW_ALL', 'request', 'View all procurement requests'),
('REQUEST_RECALL', 'request', 'Recall or close a submitted request and record the reason'),
('PROCUREMENT_VIEW_DEPARTMENT', 'request', 'View procurement activities within own department'),
('PROCUREMENT_VIEW_FACULTY', 'request', 'View procurement activities across own faculty'),
('BUDGET_CHECK', 'request', 'Verify budget availability'),

-- Committee review
('COMMITTEE_REVIEW', 'committee', 'Review procurement requests and record comments'),
('COMMITTEE_DECIDE', 'committee', 'Record committee decisions on procurement requests'),

-- Suppliers and RFQs
('SUPPLIER_VIEW', 'supplier', 'View supplier details'),
('SUPPLIER_MANAGE', 'supplier', 'Register suppliers and enter or edit supplier details'),
('RFQ_VIEW', 'supplier', 'View RFQs and supplier response tracking'),
('RFQ_MANAGE', 'supplier', 'Prepare RFQs and manage dispatch, delivery and responses'),

-- Quotations
('QUOTATION_UPLOAD', 'quotation', 'Upload scanned quotations and record received dates'),
('QUOTATION_ENTER', 'quotation', 'Correct AI-extracted drafts and enter quotation data'),
('QUOTATION_VERIFY', 'quotation', 'Verify quotation data against original documents'),
('QUOTATION_VIEW_ALL', 'quotation', 'View verified quotations'),
('QUOTATION_VIEW_OWN_REQUEST', 'quotation', 'View quotations related to own requests'),

-- Technical review and evaluation
('TECH_REVIEW_SUBMIT', 'evaluation', 'Submit technical comments on quotations for own requests'),
('EVALUATION_VIEW', 'evaluation', 'View procurement evaluation reports'),
('EVALUATION_TECHNICAL', 'evaluation', 'Record technical compliance of supplier bids'),
('EVALUATION_FINANCIAL', 'evaluation', 'Perform financial evaluation of supplier bids'),
('EVALUATION_SUBMIT', 'evaluation', 'Submit evaluation reports and recommendations'),
('JUSTIFICATION_SUBMIT', 'evaluation', 'Submit justification for selecting a higher-priced bid'),

-- Approval
('JUSTIFICATION_APPROVE', 'approval', 'Approve or reject price-deviation justifications'),
('APPROVAL_FINAL', 'approval', 'Give final approval or decline with signature'),

-- Purchase orders, delivery and acceptance
('PO_VIEW', 'order', 'View purchase orders'),
('PO_PREPARE', 'order', 'Prepare purchase orders'),
('PO_ISSUE', 'order', 'Authorise and issue purchase orders'),
('DELIVERY_RECORD', 'order', 'Record expected and actual delivery details'),
('INSPECTION_RECORD', 'order', 'Record inspection results of delivered goods'),
('ACCEPTANCE_SUBMIT', 'order', 'Submit acceptance reports and acceptance dates'),
('ORDER_RETURN', 'order', 'Return orders and record return details and dates'),
('ASSET_REGISTER', 'order', 'Register accepted goods as university assets'),

-- Reports
('REPORT_VIEW', 'report', 'View procurement reports and delay dashboards')

ON CONFLICT (code) DO NOTHING;


-- ---------------------------------------------------------------------
-- 10.3 SYSTEM_ADMIN permission template
-- All permissions except AUDIT_VIEW
-- ---------------------------------------------------------------------

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'SYSTEM_ADMIN'
  AND p.code <> 'AUDIT_VIEW'
ON CONFLICT (role_id, permission_id) DO NOTHING;


-- ---------------------------------------------------------------------
-- 10.4 Other role-permission templates
-- ---------------------------------------------------------------------

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM (
    VALUES

    -- Procurement Committee Chair (12)
    ('PC_CHAIR', 'REQUEST_VIEW_ALL'),
    ('PC_CHAIR', 'REQUEST_RECALL'),
    ('PC_CHAIR', 'COMMITTEE_REVIEW'),
    ('PC_CHAIR', 'COMMITTEE_DECIDE'),
    ('PC_CHAIR', 'SUPPLIER_VIEW'),
    ('PC_CHAIR', 'RFQ_VIEW'),
    ('PC_CHAIR', 'QUOTATION_VIEW_ALL'),
    ('PC_CHAIR', 'EVALUATION_VIEW'),
    ('PC_CHAIR', 'JUSTIFICATION_APPROVE'),
    ('PC_CHAIR', 'APPROVAL_FINAL'),
    ('PC_CHAIR', 'PO_VIEW'),
    ('PC_CHAIR', 'REPORT_VIEW'),

    -- Senior Assistant Bursar (13)
    ('SAB', 'REQUEST_VIEW_ALL'),
    ('SAB', 'BUDGET_CHECK'),
    ('SAB', 'SUPPLIER_VIEW'),
    ('SAB', 'SUPPLIER_MANAGE'),
    ('SAB', 'RFQ_VIEW'),
    ('SAB', 'RFQ_MANAGE'),
    ('SAB', 'QUOTATION_VERIFY'),
    ('SAB', 'QUOTATION_VIEW_ALL'),
    ('SAB', 'EVALUATION_VIEW'),
    ('SAB', 'PO_VIEW'),
    ('SAB', 'PO_PREPARE'),
    ('SAB', 'PO_ISSUE'),
    ('SAB', 'REPORT_VIEW'),

    -- Management Assistant (10)
    ('MA', 'REQUEST_VIEW_ALL'),
    ('MA', 'SUPPLIER_VIEW'),
    ('MA', 'SUPPLIER_MANAGE'),
    ('MA', 'RFQ_VIEW'),
    ('MA', 'QUOTATION_UPLOAD'),
    ('MA', 'QUOTATION_ENTER'),
    ('MA', 'QUOTATION_VIEW_ALL'),
    ('MA', 'PO_VIEW'),
    ('MA', 'DELIVERY_RECORD'),
    ('MA', 'ASSET_REGISTER'),

    -- Technical Evaluator (9)
    ('TECH_EVALUATOR', 'REQUEST_VIEW_ALL'),
    ('TECH_EVALUATOR', 'QUOTATION_VIEW_ALL'),
    ('TECH_EVALUATOR', 'EVALUATION_VIEW'),
    ('TECH_EVALUATOR', 'EVALUATION_TECHNICAL'),
    ('TECH_EVALUATOR', 'EVALUATION_FINANCIAL'),
    ('TECH_EVALUATOR', 'EVALUATION_SUBMIT'),
    ('TECH_EVALUATOR', 'JUSTIFICATION_SUBMIT'),
    ('TECH_EVALUATOR', 'PO_VIEW'),
    ('TECH_EVALUATOR', 'INSPECTION_RECORD'),

    -- Applicant (6)
    ('APPLICANT', 'REQUEST_CREATE'),
    ('APPLICANT', 'REQUEST_VIEW_OWN'),
    ('APPLICANT', 'QUOTATION_VIEW_OWN_REQUEST'),
    ('APPLICANT', 'TECH_REVIEW_SUBMIT'),
    ('APPLICANT', 'ACCEPTANCE_SUBMIT'),
    ('APPLICANT', 'ORDER_RETURN'),

    -- Head of Department (1)
    ('HOD', 'PROCUREMENT_VIEW_DEPARTMENT'),

    -- Dean (1)
    ('DEAN', 'PROCUREMENT_VIEW_FACULTY')

) AS rp(role_code, permission_code)
JOIN roles r ON r.code = rp.role_code
JOIN permissions p ON p.code = rp.permission_code

ON CONFLICT (role_id, permission_id) DO NOTHING;


-- ---------------------------------------------------------------------
-- 10.5 Verify generated role and permission templates
-- ---------------------------------------------------------------------

SELECT
    r.code AS role_code,
    r.name AS role_name,
    COUNT(rp.permission_id) AS permission_count
FROM roles r
LEFT JOIN role_permissions rp ON rp.role_id = r.id
GROUP BY r.id, r.code, r.name
ORDER BY r.id;

SELECT
    p.module,
    COUNT(*) AS permission_count
FROM permissions p
GROUP BY p.module
ORDER BY p.module;

SELECT
    COUNT(*) AS total_permissions
FROM permissions;

SELECT
    COUNT(*) AS total_role_permission_assignments
FROM role_permissions;

-- =====================================================
-- 1. DEPARTMENTS
-- =====================================================

INSERT INTO departments (code, name, faculty) VALUES

    -- Faculty of Animal Science and Export Agriculture
    ('ANS', 'Animal Science',
        'Faculty of Animal Science and Export Agriculture'),

    ('EAG', 'Export Agriculture',
        'Faculty of Animal Science and Export Agriculture'),

    ('FST', 'Food Science and Technology',
        'Faculty of Animal Science and Export Agriculture'),

    -- Faculty of Applied Sciences
    ('CSI', 'Computer Science and Informatics',
        'Faculty of Applied Sciences'),

    ('DST', 'Science and Technology',
        'Faculty of Applied Sciences'),

    ('AES', 'Applied Earth Sciences',
        'Faculty of Applied Sciences'),

    -- Faculty of Management
    ('MGS', 'Management Science',
        'Faculty of Management'),

    ('TS', 'Tourism Studies',
        'Faculty of Management'),

    -- Faculty of Technological Studies
    ('ET', 'Engineering Technology',
        'Faculty of Technological Studies'),

    ('BST', 'Biosystems Technology',
        'Faculty of Technological Studies'),

    ('ICT', 'Information and Communication Technology',
        'Faculty of Technological Studies')

ON CONFLICT (code) DO NOTHING;

-- Sample users (one per role, no passwords stored in SQL)
INSERT INTO users (
    email, full_name, employee_no, designation,
    department_id, role_id, phone, status, must_change_password, verified_at
)
SELECT
    v.email,
    v.full_name,
    v.employee_no,
    v.designation,
    d.id,
    r.id,
    v.phone,
    'VERIFIED',
    true,
    now()
FROM (
    VALUES
        ('admin@uwu.ac.lk',     'System Administrator',   'EMP-ADMIN-01', 'System Administrator',       'CSI', 'SYSTEM_ADMIN',  '+94550000001'),
        ('pcchair@uwu.ac.lk',   'Dr. Kamal Silva',        'EMP-PCC-01',   'Procurement Committee Chair','MGS', 'PC_CHAIR',      '+94550000002'),
        ('sab@uwu.ac.lk',       'Nimali Jayawardena',     'EMP-SAB-01',   'Senior Assistant Bursar',    'MGS', 'SAB',           '+94550000003'),
        ('ma@uwu.ac.lk',        'Kasun Perera',           'EMP-MA-01',    'Management Assistant',       'CSI', 'MA',            '+94550000004'),
        ('evaluator@uwu.ac.lk', 'Eng. Ruwan Bandara',     'EMP-TE-01',    'Technical Evaluator',        'ET',  'TECH_EVALUATOR', '+94550000005'),
        ('applicant@uwu.ac.lk', 'Dr. Sanduni Fernando',   'EMP-APP-01',   'Senior Lecturer',            'CSI', 'APPLICANT',     '+94550000006'),
        ('hod.csi@uwu.ac.lk',   'Prof. Ajith Kumara',     'EMP-HOD-01',   'Head of Department - CSI',   'CSI', 'HOD',           '+94550000007'),
        ('dean.fas@uwu.ac.lk',  'Prof. Malini Dissanayake','EMP-DEAN-01', 'Dean - Applied Sciences',    'DST', 'DEAN',          '+94550000008')
) AS v(email, full_name, employee_no, designation, dept_code, role_code, phone)
JOIN departments d ON d.code = v.dept_code
JOIN roles r       ON r.code = v.role_code
ON CONFLICT (employee_no) DO NOTHING;

-- Copy each sample user's permissions from their role's template
INSERT INTO user_permissions (user_id, permission_id)
SELECT u.id, rp.permission_id
FROM users u
JOIN role_permissions rp ON rp.role_id = u.role_id
WHERE u.employee_no IN (
    'EMP-ADMIN-01', 'EMP-PCC-01', 'EMP-SAB-01', 'EMP-MA-01',
    'EMP-TE-01', 'EMP-APP-01', 'EMP-HOD-01', 'EMP-DEAN-01'
)
ON CONFLICT (user_id, permission_id) DO NOTHING;

-- Verify user permission counts
SELECT u.employee_no, r.code AS role_code, COUNT(up.permission_id) AS assigned_permissions
FROM users u
JOIN roles r ON r.id = u.role_id
LEFT JOIN user_permissions up ON up.user_id = u.id
GROUP BY u.id, u.employee_no, r.code
ORDER BY u.id;

INSERT INTO suppliers (
    company_name, business_reg_no, category, contact_person, email, phone, address
) VALUES
    ('ABC Technologies (Pvt) Ltd',   'PV-44821', 'IT & Computing',        'Ruwan Bandara',       'sales@abctechnologies.lk',   '+94 11 268 4410', 'No. 42, Dharmapala Mawatha, Colombo 03'),
    ('Lanka AV Solutions (Pvt) Ltd', 'PV-31904', 'Audio Visual',          'Dilini Perera',       'quotes@lankaav.lk',          '+94 11 255 9182', 'No. 18, Havelock Road, Colombo 05'),
    ('MetroTech Systems',            'PV-52019', 'Audio Visual',          'Sahan Wijeratne',     'procurement@metrotech.lk',   '+94 11 230 7741', 'No. 105, Galle Road, Colombo 04'),
    ('Ceylon Enterprise Networks',   'PV-61890', 'Networking',            'Tharindu Silva',      'rfq@ceylonnetworks.lk',      '+94 11 244 8820', 'Level 4, Access Towers, Colombo 02'),
    ('Horizon IT Distributors',      'PV-40275', 'Networking',            'Nethmi Jayawardena',  'orders@horizonit.lk',        '+94 11 286 3390', 'No. 78, Kotte Road, Rajagiriya'),
    ('Precision Tooling Co.',        'PV-29811', 'Laboratory & Workshop', 'Mahesh Gunasekara',   'sales@precisiontooling.lk',  '+94 81 223 4490', 'No. 14, Peradeniya Road, Kandy'),
    ('SafeGuard Industrial Lanka',   'PV-37112', 'Safety Equipment',      'Chathura Senanayake', 'info@safeguardlanka.lk',     '+94 11 291 5520', 'No. 60, Peliyagoda Industrial Zone, Kelaniya');