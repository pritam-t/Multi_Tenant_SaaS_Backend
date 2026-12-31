-- System roles of every tenant (spec 4.4). Repeatable, so a new permission added here reaches
-- existing tenants at the next startup and new tenants during provisioning.
INSERT INTO roles (id, name, description, system_role) VALUES
    (gen_random_uuid(), 'TENANT_ADMIN', 'Full administration of this tenant', true),
    (gen_random_uuid(), 'TENANT_USER',  'Regular user: own profile only', true)
ON CONFLICT (name) DO UPDATE SET description = EXCLUDED.description, system_role = true;

INSERT INTO role_permissions (role_id, permission_code)
SELECT roles.id, granted.code
FROM roles
CROSS JOIN (VALUES
    ('USER_READ'), ('USER_CREATE'), ('USER_UPDATE'), ('USER_DELETE'),
    ('ROLE_READ'), ('ROLE_MANAGE'), ('ROLE_ASSIGN'),
    ('TENANT_READ')
) AS granted (code)
WHERE roles.name = 'TENANT_ADMIN'
ON CONFLICT DO NOTHING;
