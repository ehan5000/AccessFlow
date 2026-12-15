-- AccessFlow initial schema.
--
-- Design notes:
--  * Business invariants are enforced in the database as well as in the service layer, so that
--    a bug, a race between two application instances or a manual SQL session cannot violate them.
--  * Enumerations are stored as VARCHAR + CHECK rather than native PG enums: adding a value is a
--    plain constraint change and Hibernate maps them with @Enumerated(STRING) without custom types.
--  * Every mutable aggregate carries a "version" column for optimistic locking.

-- ---------------------------------------------------------------------------------------------
-- Users
-- ---------------------------------------------------------------------------------------------
CREATE TABLE app_user (
    id                    UUID         PRIMARY KEY,
    email                 VARCHAR(254) NOT NULL,
    full_name             VARCHAR(120) NOT NULL,
    password_hash         VARCHAR(100) NOT NULL,
    role                  VARCHAR(20)  NOT NULL,
    department            VARCHAR(80)  NOT NULL,
    job_title             VARCHAR(120),
    enabled               BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_login_attempts INTEGER      NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    last_login_at         TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT ck_app_user_role CHECK (role IN ('EMPLOYEE', 'APPROVER', 'ADMIN')),
    CONSTRAINT ck_app_user_failed_attempts CHECK (failed_login_attempts >= 0),
    CONSTRAINT ck_app_user_email_lowercase CHECK (email = lower(email))
);

CREATE UNIQUE INDEX ux_app_user_email ON app_user (email);
CREATE INDEX ix_app_user_role ON app_user (role);

-- ---------------------------------------------------------------------------------------------
-- Protected resources (applications, databases, repositories, environments, internal services)
-- ---------------------------------------------------------------------------------------------
CREATE TABLE protected_resource (
    id             UUID          PRIMARY KEY,
    name           VARCHAR(120)  NOT NULL,
    type           VARCHAR(30)   NOT NULL,
    description    VARCHAR(1000) NOT NULL,
    sensitivity    VARCHAR(20)   NOT NULL,
    owner_id       UUID          NOT NULL REFERENCES app_user (id),
    max_grant_days INTEGER,
    archived_at    TIMESTAMPTZ,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,
    version        BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT ck_resource_type CHECK (type IN ('APPLICATION', 'DATABASE', 'REPOSITORY', 'ENVIRONMENT', 'INTERNAL_SERVICE')),
    CONSTRAINT ck_resource_sensitivity CHECK (sensitivity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_resource_max_grant_days CHECK (max_grant_days IS NULL OR max_grant_days BETWEEN 1 AND 365),
    -- High-risk resources must only ever be granted for a bounded period.
    CONSTRAINT ck_resource_sensitive_is_time_bound CHECK (sensitivity IN ('LOW', 'MEDIUM') OR max_grant_days IS NOT NULL)
);

CREATE UNIQUE INDEX ux_protected_resource_name ON protected_resource (lower(name));
CREATE INDEX ix_protected_resource_owner ON protected_resource (owner_id);

-- ---------------------------------------------------------------------------------------------
-- Access requests
-- ---------------------------------------------------------------------------------------------
CREATE TABLE access_request (
    id               UUID          PRIMARY KEY,
    requester_id     UUID          NOT NULL REFERENCES app_user (id),
    resource_id      UUID          NOT NULL REFERENCES protected_resource (id),
    permission_level VARCHAR(10)   NOT NULL,
    justification    VARCHAR(1000) NOT NULL,
    duration_days    INTEGER,
    status           VARCHAR(20)   NOT NULL,
    reviewer_id      UUID          REFERENCES app_user (id),
    review_comment   VARCHAR(1000),
    decided_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    version          BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT ck_request_permission_level CHECK (permission_level IN ('READ', 'WRITE', 'ADMIN')),
    CONSTRAINT ck_request_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT ck_request_justification_length CHECK (char_length(btrim(justification)) >= 20),
    CONSTRAINT ck_request_duration CHECK (duration_days IS NULL OR duration_days BETWEEN 1 AND 365),
    -- Segregation of duties: nobody may review their own request.
    CONSTRAINT ck_request_no_self_review CHECK (reviewer_id IS NULL OR reviewer_id <> requester_id),
    -- Decision columns must agree with the lifecycle state.
    CONSTRAINT ck_request_decision_consistency CHECK (
        (status = 'PENDING'                  AND decided_at IS NULL     AND reviewer_id IS NULL)
     OR (status IN ('APPROVED', 'REJECTED')  AND decided_at IS NOT NULL AND reviewer_id IS NOT NULL)
     OR (status = 'CANCELLED'                AND decided_at IS NOT NULL AND reviewer_id IS NULL)
    )
);

-- At most one open request per person and resource (guards against double submits / races).
CREATE UNIQUE INDEX ux_access_request_one_pending
    ON access_request (requester_id, resource_id) WHERE status = 'PENDING';
CREATE INDEX ix_access_request_status_created ON access_request (status, created_at DESC);
CREATE INDEX ix_access_request_requester ON access_request (requester_id, created_at DESC);
CREATE INDEX ix_access_request_resource ON access_request (resource_id);
CREATE INDEX ix_access_request_decided ON access_request (decided_at) WHERE decided_at IS NOT NULL;

-- ---------------------------------------------------------------------------------------------
-- Access grants (effective permissions)
-- ---------------------------------------------------------------------------------------------
CREATE TABLE access_grant (
    id                UUID         PRIMARY KEY,
    user_id           UUID         NOT NULL REFERENCES app_user (id),
    resource_id       UUID         NOT NULL REFERENCES protected_resource (id),
    permission_level  VARCHAR(10)  NOT NULL,
    status            VARCHAR(20)  NOT NULL,
    source_request_id UUID         UNIQUE REFERENCES access_request (id),
    granted_by_id     UUID         NOT NULL REFERENCES app_user (id),
    granted_at        TIMESTAMPTZ  NOT NULL,
    expires_at        TIMESTAMPTZ,
    ended_at          TIMESTAMPTZ,
    ended_by_id       UUID         REFERENCES app_user (id),
    end_reason        VARCHAR(500),
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT ck_grant_permission_level CHECK (permission_level IN ('READ', 'WRITE', 'ADMIN')),
    CONSTRAINT ck_grant_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED', 'SUPERSEDED')),
    CONSTRAINT ck_grant_expiry_after_grant CHECK (expires_at IS NULL OR expires_at > granted_at),
    CONSTRAINT ck_grant_end_consistency CHECK (
        (status = 'ACTIVE' AND ended_at IS NULL) OR (status <> 'ACTIVE' AND ended_at IS NOT NULL)
    )
);

-- The core "no duplicate grants" guarantee: one live grant per person and resource.
CREATE UNIQUE INDEX ux_access_grant_one_active
    ON access_grant (user_id, resource_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_access_grant_expiring ON access_grant (expires_at) WHERE status = 'ACTIVE';
CREATE INDEX ix_access_grant_user ON access_grant (user_id, status);
CREATE INDEX ix_access_grant_resource ON access_grant (resource_id, status);

-- ---------------------------------------------------------------------------------------------
-- Refresh tokens (rotated on every use; reuse of a rotated token revokes the whole family)
-- ---------------------------------------------------------------------------------------------
CREATE TABLE refresh_token (
    id             UUID         PRIMARY KEY,
    user_id        UUID         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash     VARCHAR(64)  NOT NULL,
    family_id      UUID         NOT NULL,
    issued_at      TIMESTAMPTZ  NOT NULL,
    expires_at     TIMESTAMPTZ  NOT NULL,
    revoked_at     TIMESTAMPTZ,
    revoked_reason VARCHAR(40),
    replaced_by_id UUID,
    created_ip     VARCHAR(45),
    user_agent     VARCHAR(255)
);

CREATE UNIQUE INDEX ux_refresh_token_hash ON refresh_token (token_hash);
CREATE INDEX ix_refresh_token_family ON refresh_token (family_id);
CREATE INDEX ix_refresh_token_user ON refresh_token (user_id);

-- ---------------------------------------------------------------------------------------------
-- Audit log (append-only)
-- ---------------------------------------------------------------------------------------------
CREATE TABLE audit_event (
    id           BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at  TIMESTAMPTZ  NOT NULL,
    actor_id     UUID,
    actor_email  VARCHAR(254),
    action       VARCHAR(50)  NOT NULL,
    outcome      VARCHAR(10)  NOT NULL,
    entity_type  VARCHAR(40),
    entity_id    VARCHAR(64),
    resource_id  UUID,
    summary      VARCHAR(500) NOT NULL,
    before_state JSONB,
    after_state  JSONB,
    ip_address   VARCHAR(45),
    request_id   VARCHAR(64),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE'))
);

CREATE INDEX ix_audit_event_occurred ON audit_event (occurred_at DESC);
CREATE INDEX ix_audit_event_action ON audit_event (action, occurred_at DESC);
CREATE INDEX ix_audit_event_actor ON audit_event (actor_id, occurred_at DESC);
CREATE INDEX ix_audit_event_resource ON audit_event (resource_id, occurred_at DESC);

-- The application never updates or deletes audit rows; the database refuses to as well, so the
-- log stays tamper-evident even against a compromised application credential.
CREATE FUNCTION audit_event_is_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_event is append-only: % is not permitted', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER tr_audit_event_no_update_delete
    BEFORE UPDATE OR DELETE ON audit_event
    FOR EACH ROW EXECUTE FUNCTION audit_event_is_append_only();

CREATE TRIGGER tr_audit_event_no_truncate
    BEFORE TRUNCATE ON audit_event
    FOR EACH STATEMENT EXECUTE FUNCTION audit_event_is_append_only();
