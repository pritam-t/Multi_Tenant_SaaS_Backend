package com.pritam.saasbackend.tenant.context;

import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The tenant the current thread works for. Set from verified data only: the {@code tid} claim of a
 * checked token, the slug at login, or the path of an audited platform request.
 * <p>
 * Always opened with try-with-resources (or {@link #call}), so it cannot outlive the request on a
 * pooled thread. With no tenant set, tenant tables are not reachable at all: queries fail.
 */
public final class TenantContext {

    private static final ThreadLocal<Tenant> CURRENT = new ThreadLocal<>();

    public record Tenant(UUID id, String schemaName) {

        public Tenant {
            SchemaName.requireTenantSchema(schemaName);
        }
    }

    /** Restores the previous state when closed. */
    public interface Scope extends AutoCloseable {

        @Override
        void close();
    }

    private TenantContext() {
    }

    public static Scope open(Tenant tenant) {
        // An open transaction already has a connection with its own search_path. Switching now
        // would silently keep using the old tenant, so refuse.
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The tenant cannot change inside a transaction");
        }
        Tenant previous = CURRENT.get();
        CURRENT.set(tenant);
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    public static <T> T call(Tenant tenant, Supplier<T> action) {
        try (Scope ignored = open(tenant)) {
            return action.get();
        }
    }

    public static Optional<Tenant> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static Tenant require() {
        return current().orElseThrow(() -> new IllegalStateException("No tenant is set for this thread"));
    }
}
