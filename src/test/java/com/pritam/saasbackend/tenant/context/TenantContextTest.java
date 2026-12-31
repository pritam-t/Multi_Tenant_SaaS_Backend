package com.pritam.saasbackend.tenant.context;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class TenantContextTest {

    private static final TenantContext.Tenant A = new TenantContext.Tenant(UUID.randomUUID(), "t_aaaaaaaaaaaa");
    private static final TenantContext.Tenant B = new TenantContext.Tenant(UUID.randomUUID(), "t_bbbbbbbbbbbb");

    @AfterEach
    void nothingLeaks() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    void isClearedAfterwards() {
        assertThat(TenantContext.call(A, TenantContext::require)).isEqualTo(A);
    }

    @Test
    void isClearedAfterAnException() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() ->
                TenantContext.call(A, () -> {
                    throw new UnsupportedOperationException();
                }));
    }

    @Test
    void nestedScopeRestoresTheOuterTenant() {
        try (TenantContext.Scope ignored = TenantContext.open(A)) {
            assertThat(TenantContext.call(B, TenantContext::require)).isEqualTo(B);
            assertThat(TenantContext.require()).isEqualTo(A);
        }
    }

    @Test
    void cannotSwitchInsideATransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThatIllegalStateException().isThrownBy(() -> TenantContext.open(A));
    }

    @Test
    void requireFailsWithoutATenant() {
        assertThatIllegalStateException().isThrownBy(TenantContext::require);
    }

    @Test
    void cannotHoldAnInvalidSchemaName() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TenantContext.Tenant(UUID.randomUUID(), "public"));
    }
}
