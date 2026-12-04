-- Reconciles public.platform_users (created in V2) with spec 4.2.
-- tokens_valid_after is added in Phase 3b together with its behaviour.

ALTER TABLE public.platform_users
    ADD COLUMN IF NOT EXISTS platform_role VARCHAR(30) NOT NULL DEFAULT 'SUPER_ADMIN';

ALTER TABLE public.platform_users
    ADD CONSTRAINT chk_platform_users_platform_role
        CHECK (platform_role IN ('SUPER_ADMIN'));

-- V2's UNIQUE(email) is case-sensitive: 'A@x.com' and 'a@x.com' could both exist.
-- Replace it with a unique index on lower(email); lookups use lower(email) too.
ALTER TABLE public.platform_users
    DROP CONSTRAINT IF EXISTS platform_users_email_key;

CREATE UNIQUE INDEX IF NOT EXISTS uk_platform_users_email_lower
    ON public.platform_users (lower(email));
