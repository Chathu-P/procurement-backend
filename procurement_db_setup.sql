-- =====================================================================
-- procurement_db_setup.sql
-- University Procurement Management System
-- Authentication and permission-based access control for a new database.
-- Audit tables (filled by database triggers) exist only for the most
-- critical tables: users and user_permissions.            PostgreSQL 14+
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

-- ---------------------------------------------------------------------
-- 5. Audit tables (audit schema) - ONLY the most critical tables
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

-- ---------------------------------------------------------------------
-- 6. Audit trigger functions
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
        id, email, full_name, employee_no, designation, department_id, phone,
        status, status_reason, verified_by_id, verified_at,
        password_changed_at, must_change_password, created_at, updated_at)
    VALUES (
        left(TG_OP, 1), audit.current_actor(), audit.current_client_ip(),
        r.id, r.email, r.full_name, r.employee_no, r.designation, r.department_id, r.phone,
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

-- ---------------------------------------------------------------------
-- 7. Attach the audit triggers
-- ---------------------------------------------------------------------

CREATE TRIGGER trg_users_audit AFTER INSERT OR UPDATE OR DELETE ON users
    FOR EACH ROW EXECUTE FUNCTION audit.fn_users_aud();
CREATE TRIGGER trg_user_permissions_audit AFTER INSERT OR UPDATE OR DELETE ON user_permissions
    FOR EACH ROW EXECUTE FUNCTION audit.fn_user_permissions_aud();

-- ---------------------------------------------------------------------
-- 8. Make the audit tables insert-only (second line of defence)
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
    FOREACH t IN ARRAY ARRAY['users_aud','user_permissions_aud']
    LOOP
        EXECUTE format('CREATE TRIGGER trg_%1$s_immutable BEFORE UPDATE OR DELETE ON audit.%1$I
                         FOR EACH ROW EXECUTE FUNCTION audit.prevent_modification()', t);
        EXECUTE format('CREATE TRIGGER trg_%1$s_no_truncate BEFORE TRUNCATE ON audit.%1$I
                         FOR EACH STATEMENT EXECUTE FUNCTION audit.prevent_modification()', t);
    END LOOP;
END $$;

-- ---------------------------------------------------------------------
-- 9. Privileges for the application role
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

-- The application can read audit data but can never write it directly.
-- Rows are written only by the SECURITY DEFINER trigger functions.
GRANT SELECT ON ALL TABLES IN SCHEMA audit TO procurement_app;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON ALL TABLES IN SCHEMA audit FROM procurement_app;

-- ---------------------------------------------------------------------
-- 10. Seed data
-- ---------------------------------------------------------------------

INSERT INTO roles (code, name, description) VALUES
 ('SYSTEM_ADMIN',        'System Administrator',            'Manages users and their permissions'),
 ('APPLICANT',           'Applicant (Requester)',           'Creates requests and gives technical review'),
 ('HOD',                 'Head of Department',              'Reviews departmental requests'),
 ('DEAN',                'Dean',                            'Reviews faculty-level requests'),
 ('FINANCE_OFFICER',     'Finance Officer',                 'Verifies budget availability'),
 ('PROCUREMENT_OFFICER', 'Procurement Officer',             'Manages invitations, dispatch tracking and coordination'),
 ('DATA_ENTRY',          'Procurement Data Entry Staff',    'Enters and verifies quotation data'),

INSERT INTO permissions (code, module, description) VALUES
 ('USER_VIEW',              'auth',  'View users'),
 ('USER_CREATE',            'auth',  'Create users'),
 ('USER_UPDATE',            'auth',  'Update users'),
 ('USER_SUSPEND',           'auth',  'Suspend or deactivate users'),
 ('USER_RESET_CREDENTIALS', 'auth',  'Send a new setup link or temporary password to a user'),
 ('PERMISSION_ASSIGN',      'auth',  'Add or remove permissions of a user'),
 ('ROLE_VIEW',              'auth',  'View roles and permissions'),
 ('AUDIT_VIEW',             'audit', 'View audit history');

-- Permission set of the System Administrator role: all auth permissions,
-- but NOT audit (separation of duties).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.module = 'auth'
WHERE r.code = 'SYSTEM_ADMIN';

-- Permission set of the Auditor role: read-only.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p
  ON p.code IN ('USER_VIEW', 'ROLE_VIEW', 'AUDIT_VIEW')
WHERE r.code = 'AUDITOR';

-- Permissions for later modules (request, quotation, evaluation, ...) and the
-- permission sets of the other roles are added when those modules are built.

-- ---------------------------------------------------------------------
-- 11. Departments (examples). Departments are maintained here by the
--     DB administrator. Replace with the real list and remove the "-- ".
-- ---------------------------------------------------------------------

-- INSERT INTO departments (code, name, faculty) VALUES
--  ('CS',  'Computer Science',  'Faculty of Applied Sciences'),
--  ('ENG', 'Engineering',       'Faculty of Technology');

-- ---------------------------------------------------------------------
-- 12. FIRST SYSTEM ADMINISTRATOR (optional)
--     The account has no password. The admin gets a setup link by email
--     through the application. Replace the email address, remove the
--     leading "-- " from the lines below, and run them.
-- ---------------------------------------------------------------------

-- INSERT INTO users (email, full_name, employee_no, designation, status, must_change_password, verified_at)
-- VALUES ('your.admin@uwu.ac.lk', 'System Administrator', 'ADMIN-001', 'System Administrator', 'VERIFIED', true, now());
--
-- INSERT INTO user_permissions (user_id, permission_id)
-- SELECT u.id, rp.permission_id
-- FROM users u
-- CROSS JOIN roles r
-- JOIN role_permissions rp ON rp.role_id = r.id
-- WHERE u.email = 'your.admin@uwu.ac.lk' AND r.code = 'SYSTEM_ADMIN';

-- ---------------------------------------------------------------------
-- 13. Quick check (optional)
-- ---------------------------------------------------------------------
-- \dt public.*          -- 9 tables
-- \dt audit.*           -- 2 audit tables
-- SELECT count(*) FROM roles;         -- 14
-- SELECT count(*) FROM permissions;   -- 8
