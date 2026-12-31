-- Tenant provisioning state machine (spec 4.1, 8.5, 8.6).

-- Two companies may share a display name; the slug is the identifier.
ALTER TABLE public.tenants DROP CONSTRAINT uk_tenants_name;

-- Last provisioning or migration failure, for operators. Never returned by the API.
ALTER TABLE public.tenants ADD COLUMN last_error VARCHAR(500);

-- Last line of defence for a value that ends up as an SQL identifier.
ALTER TABLE public.tenants ADD CONSTRAINT chk_tenants_schema_name
    CHECK (schema_name ~ '^t_[a-z0-9]{6,40}$');

ALTER TABLE public.tenants ADD CONSTRAINT chk_tenants_status
    CHECK (status IN ('PROVISIONING', 'PROVISIONING_FAILED', 'ACTIVE', 'SUSPENDED', 'MIGRATION_FAILED'));

ALTER TABLE public.permissions ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();
