package com.pritam.saasbackend.tenantuser.application;

import com.pritam.saasbackend.role.domain.Role;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pure cache logic. What the cached rights lead to is covered by the HTTP tests. */
class TenantUserAccessTest {

    private static final TenantContext.Tenant A = new TenantContext.Tenant(UUID.randomUUID(), "t_aaaaaaaaaaaa");
    private static final TenantContext.Tenant B = new TenantContext.Tenant(UUID.randomUUID(), "t_bbbbbbbbbbbb");
    private static final UUID USER = UUID.randomUUID();

    private final TenantUserRepository repository = mock(TenantUserRepository.class);
    private final TenantUserAccess access = new TenantUserAccess(repository);

    @Test
    void sameUserIdInTwoTenantsIsCachedSeparately() {
        when(repository.findWithPermissionsById(USER))
                .thenReturn(Optional.of(userWith("USER_READ")), Optional.of(userWith("ROLE_READ")));

        assertThat(permissions(A)).containsExactly("USER_READ");
        assertThat(permissions(B)).containsExactly("ROLE_READ");
        assertThat(permissions(A)).containsExactly("USER_READ");
        verify(repository, times(2)).findWithPermissionsById(any());
    }

    @Test
    void aLoadThatStartedBeforeTheEvictionCannotCacheOldRights() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch finishLoading = new CountDownLatch(1);
        when(repository.findWithPermissionsById(USER))
                .thenAnswer(call -> {
                    loading.countDown();
                    finishLoading.await(10, TimeUnit.SECONDS);
                    return Optional.of(userWith("USER_DELETE"));
                })
                .thenReturn(Optional.of(userWith("USER_READ")));

        CompletableFuture<Set<String>> slowRequest = CompletableFuture.supplyAsync(() -> permissions(A));
        assertThat(loading.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Void> eviction = CompletableFuture.runAsync(() -> evict(A));
        // Give the eviction time to run into the load that is still in progress.
        Thread.sleep(200);
        finishLoading.countDown();
        slowRequest.get(10, TimeUnit.SECONDS);
        eviction.get(10, TimeUnit.SECONDS);

        assertThat(permissions(A)).containsExactly("USER_READ");
    }

    private Set<String> permissions(TenantContext.Tenant tenant) {
        return TenantContext.call(tenant, () -> access.find(USER).orElseThrow().permissions());
    }

    private void evict(TenantContext.Tenant tenant) {
        TenantContext.call(tenant, () -> {
            access.evict(USER);
            return null;
        });
    }

    private static TenantUser userWith(String permission) {
        return new TenantUser("u@example.com", null, "hash", new Role("R", null, Set.of(permission)));
    }
}
