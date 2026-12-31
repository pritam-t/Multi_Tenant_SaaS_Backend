package com.pritam.saasbackend.tenant.routing;

import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.stereotype.Component;

/**
 * Tells Hibernate which schema a new session belongs to (spec 8.1). Without a tenant this is
 * {@code public}, where no tenant table exists, so tenant queries fail instead of leaking.
 * Public entities name their schema explicitly and work in every session.
 */
@Component
public class TenantSchemaResolver implements CurrentTenantIdentifierResolver<String> {

    @Override
    public String resolveCurrentTenantIdentifier() {
        return TenantContext.current().map(TenantContext.Tenant::schemaName).orElse(SchemaName.PUBLIC);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }
}
