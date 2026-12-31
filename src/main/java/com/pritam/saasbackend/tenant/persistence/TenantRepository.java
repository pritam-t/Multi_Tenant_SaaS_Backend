package com.pritam.saasbackend.tenant.persistence;

import com.pritam.saasbackend.tenant.domain.Tenant;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {

    Optional<Tenant> findBySlug(String slug);

    long countByStatus(TenantStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Tenant t where t.id = :id")
    Optional<Tenant> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Claims a tenant for a provisioning retry. One atomic UPDATE, so of two parallel retries only
     * one gets a row. A tenant stuck in PROVISIONING (the server died halfway) can be claimed once
     * it has not changed for a while.
     *
     * @return 1 if claimed, 0 otherwise
     */
    @Modifying
    @Query("""
            update Tenant t
            set t.status = com.pritam.saasbackend.tenant.domain.TenantStatus.PROVISIONING, t.updatedAt = :now
            where t.id = :id
              and (t.status = com.pritam.saasbackend.tenant.domain.TenantStatus.PROVISIONING_FAILED
                or (t.status = com.pritam.saasbackend.tenant.domain.TenantStatus.PROVISIONING
                    and t.updatedAt < :stuckBefore))
            """)
    int claimForRetry(
            @Param("id") UUID id, @Param("now") OffsetDateTime now, @Param("stuckBefore") OffsetDateTime stuckBefore);
}
