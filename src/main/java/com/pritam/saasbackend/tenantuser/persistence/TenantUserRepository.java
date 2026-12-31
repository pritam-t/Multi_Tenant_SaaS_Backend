package com.pritam.saasbackend.tenantuser.persistence;

import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/** Works only inside a TenantContext; without one the table does not exist. */
public interface TenantUserRepository extends JpaRepository<TenantUser, UUID> {

    @Query("select u from TenantUser u where lower(u.email) = lower(:email)")
    Optional<TenantUser> findByEmailIgnoringCase(@Param("email") String email);

    @Query("select count(u) > 0 from TenantUser u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoringCase(@Param("email") String email);

    /** The user's row is the mutex for everything about their sessions (see RefreshTokenService). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from TenantUser u where u.id = :id")
    Optional<TenantUser> findByIdForUpdate(@Param("id") UUID id);
}
