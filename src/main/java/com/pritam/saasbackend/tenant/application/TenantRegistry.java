package com.pritam.saasbackend.tenant.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.Tenant;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import com.pritam.saasbackend.tenant.persistence.TenantRepository;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Cached tenant lookup, needed on every tenant request (spec 8.8). Entries are evicted when a
 * tenant changes and expire after 30 seconds anyway. The cache is local to this process: with
 * several instances, a suspension would reach the others after at most that time.
 */
@Component
public class TenantRegistry {

    private static final Duration TTL = Duration.ofSeconds(30);
    private static final int MAX_ENTRIES = 10_000;

    public record Entry(UUID id, String slug, String name, String schemaName, TenantStatus status) {

        public TenantContext.Tenant context() {
            return new TenantContext.Tenant(id, schemaName);
        }

        static Entry of(Tenant tenant) {
            return new Entry(tenant.getId(), tenant.getSlug(), tenant.getName(), tenant.getSchemaName(),
                    tenant.getStatus());
        }
    }

    private final TenantRepository tenantRepository;
    private final Cache<UUID, Entry> byId =
            Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(MAX_ENTRIES).build();
    /** A slug never changes, so this maps to the id only and never holds a stale status. */
    private final Cache<String, UUID> idBySlug =
            Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(MAX_ENTRIES).build();

    public TenantRegistry(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    // Loaded outside the cache's own lock: a loader waiting for a pool connection must not block
    // others. Unknown tenants are not cached, so a new tenant is visible at once.
    public Optional<Entry> findById(UUID id) {
        Entry cached = byId.getIfPresent(id);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<Entry> loaded = tenantRepository.findById(id).map(Entry::of);
        loaded.ifPresent(entry -> byId.put(id, entry));
        return loaded;
    }

    public Optional<Entry> findBySlug(String slug) {
        UUID cachedId = idBySlug.getIfPresent(slug);
        if (cachedId != null) {
            return findById(cachedId);
        }
        return tenantRepository.findBySlug(slug).map(tenant -> {
            idBySlug.put(slug, tenant.getId());
            return Entry.of(tenant);
        });
    }

    /** Call after the change is committed; before that, a parallel request would re-cache the old row. */
    public void evict(UUID id) {
        byId.invalidate(id);
    }
}
