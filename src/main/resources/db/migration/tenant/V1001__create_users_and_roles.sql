-- First migration of every tenant schema (spec 4.4). Tenant versions start at 1001, so they
-- never collide with public ones. Names are unqualified: Flyway sets the target schema.
-- There is no tenant_id column anywhere: the schema is the tenant.

CREATE TABLE users (
    id                 UUID         PRIMARY KEY,
    email              VARCHAR(255) NOT NULL,
    display_name       VARCHAR(100),
    password_hash      VARCHAR(255) NOT NULL,
    status             VARCHAR(30)  NOT NULL,
    tokens_valid_after TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

-- Unique within this tenant only: the same person may have an account in two tenants.
CREATE UNIQUE INDEX uk_users_email_lower ON users (lower(email));

CREATE TABLE roles (
    id          UUID         PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    -- System roles come from R__default_roles.sql and cannot be changed or deleted by the tenant.
    system_role BOOLEAN      NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_roles_name UNIQUE (name)
);

CREATE TABLE role_permissions (
    role_id         UUID         NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    -- Cross-schema FK: a role can only ever hold permissions the platform defined.
    permission_code VARCHAR(100) NOT NULL REFERENCES public.permissions (code),

    PRIMARY KEY (role_id, permission_code)
);

CREATE TABLE user_roles (
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- No cascade: a role that is still assigned cannot be deleted.
    role_id UUID NOT NULL REFERENCES roles (id),

    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX idx_user_roles_role ON user_roles (role_id);
