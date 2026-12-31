-- Global permission definitions (spec 4.3). Reference data owned by the platform.
-- Repeatable: Flyway re-runs this file whenever it changes. Every code used in @PreAuthorize must
-- be listed here, and every code here must be used (both directions are tested).
-- When adding a code, also add it to TENANT_ADMIN in tenant/R__default_roles.sql.
INSERT INTO public.permissions (id, code, description) VALUES
    (gen_random_uuid(), 'USER_READ',   'View users of the tenant'),
    (gen_random_uuid(), 'USER_CREATE', 'Create users in the tenant'),
    (gen_random_uuid(), 'USER_UPDATE', 'Enable and disable users of the tenant'),
    (gen_random_uuid(), 'USER_DELETE', 'Delete users of the tenant'),
    (gen_random_uuid(), 'ROLE_READ',   'View roles and available permissions'),
    (gen_random_uuid(), 'ROLE_MANAGE', 'Create, change and delete roles'),
    (gen_random_uuid(), 'ROLE_ASSIGN', 'Assign roles to users'),
    (gen_random_uuid(), 'TENANT_READ', 'View the configuration of the own tenant')
ON CONFLICT (code) DO UPDATE SET description = EXCLUDED.description;
