package com.pritam.saasbackend.tenant.application;

import com.pritam.saasbackend.tenant.domain.TenantStatus;
import com.pritam.saasbackend.tenant.persistence.TenantRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/** Deliberately no metric is tagged with a tenant id: one time series per tenant does not scale. */
@Component
public class TenantMetrics implements MeterBinder {

    private final TenantRepository tenantRepository;

    public TenantMetrics(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("tenants.active", tenantRepository, tenants -> tenants.countByStatus(TenantStatus.ACTIVE))
                .description("Tenants that can currently be used")
                .register(registry);
    }
}
