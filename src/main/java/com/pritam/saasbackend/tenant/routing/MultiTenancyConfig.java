package com.pritam.saasbackend.tenant.routing;

import org.hibernate.cfg.MultiTenancySettings;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Schema-per-tenant with a single EntityManagerFactory (spec 8.1). */
@Configuration
public class MultiTenancyConfig {

    @Bean
    HibernatePropertiesCustomizer schemaPerTenant(
            SchemaConnectionProvider connectionProvider, TenantSchemaResolver schemaResolver
    ) {
        return properties -> {
            properties.put(MultiTenancySettings.MULTI_TENANT_CONNECTION_PROVIDER, connectionProvider);
            properties.put(MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER, schemaResolver);
        };
    }
}
