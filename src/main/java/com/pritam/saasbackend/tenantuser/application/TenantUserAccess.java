package com.pritam.saasbackend.tenantuser.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What a tenant user may do right now, cached because every request needs it (spec 8.8).
 * Permissions are not in the token, so a change takes effect at once instead of at token expiry.
 * <p>
 * The key includes the tenant: the same user id may exist in two tenants with different rights.
 * Local to this process, like {@code TenantRegistry}; entries also expire after 30 seconds.
 */
@Component
public class TenantUserAccess {

    private static final Duration TTL = Duration.ofSeconds(30);
    private static final int MAX_ENTRIES = 50_000;

    private record Key(UUID tenantId, UUID userId) {
    }

    public record Access(
            String email, boolean active, OffsetDateTime tokensValidAfter, Set<String> permissions
    ) {

        static Access of(TenantUser user) {
            return new Access(user.getEmail(), user.isActive(), user.getTokensValidAfter(),
                    Set.copyOf(user.permissions()));
        }
    }

    private final TenantUserRepository tenantUserRepository;
    private final Cache<Key, Access> cache =
            Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(MAX_ENTRIES).build();

    public TenantUserAccess(TenantUserRepository tenantUserRepository) {
        this.tenantUserRepository = tenantUserRepository;
    }

    /** For the current tenant. Do not call inside a transaction: a miss needs its own pool connection. */
    public Optional<Access> find(UUID userId) {
        return Optional.ofNullable(cache.get(new Key(TenantContext.require().id(), userId),
                key -> tenantUserRepository.findWithPermissionsById(key.userId()).map(Access::of).orElse(null)));
    }

    /**
     * For the current tenant. Call after the commit; before it, a parallel request would re-cache
     * the old rights. A load that is already running is waited for and then discarded.
     */
    public void evict(UUID userId) {
        cache.asMap().remove(new Key(TenantContext.require().id(), userId));
    }

    public void evictAll(Collection<UUID> userIds) {
        userIds.forEach(this::evict);
    }
}
