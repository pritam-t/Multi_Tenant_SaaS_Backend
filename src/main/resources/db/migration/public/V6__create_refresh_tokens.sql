-- Refresh tokens and access-token revocation (spec 4.6, 8.8).

ALTER TABLE public.platform_users
    ADD COLUMN IF NOT EXISTS tokens_valid_after TIMESTAMPTZ;

CREATE TABLE public.refresh_tokens (
    id           UUID        PRIMARY KEY,
    subject_type VARCHAR(30) NOT NULL,
    -- No FK: a tenant user lives in a tenant schema.
    subject_id   UUID        NOT NULL,
    tenant_id    UUID,
    -- SHA-256 (hex) of the opaque token. The token itself is never stored.
    token_hash   VARCHAR(64) NOT NULL,
    -- One family per login. Every rotation adds a token to the same family.
    family_id    UUID        NOT NULL,
    -- Copied from the first token of the family: rotating never extends a session.
    expires_at   TIMESTAMPTZ NOT NULL,
    revoked_at   TIMESTAMPTZ,
    -- Set only by rotation. A token with a replacement that is presented again was stolen.
    replaced_by  UUID,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT chk_refresh_tokens_subject_type CHECK (subject_type IN ('PLATFORM', 'TENANT')),
    CONSTRAINT chk_refresh_tokens_tenant CHECK ((subject_type = 'TENANT') = (tenant_id IS NOT NULL))
);

CREATE INDEX idx_refresh_tokens_family ON public.refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_subject ON public.refresh_tokens (subject_id);
CREATE INDEX idx_refresh_tokens_expires_at ON public.refresh_tokens (expires_at);
