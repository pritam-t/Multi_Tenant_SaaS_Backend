package com.pritam.saasbackend.tenantuser.persistence;

import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Works only inside a TenantContext; without one the table does not exist. */
public interface TenantUserRepository extends JpaRepository<TenantUser, UUID> {

    @Query("select u from TenantUser u where lower(u.email) = lower(:email)")
    Optional<TenantUser> findByEmailIgnoringCase(@Param("email") String email);

    /** With roles and permissions, so it can be used after the session is closed. */
    @Query("""
            select u from TenantUser u left join fetch u.roles r left join fetch r.permissions where u.id = :id
            """)
    Optional<TenantUser> findWithPermissionsById(@Param("id") UUID id);

    @Query("select count(u) > 0 from TenantUser u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoringCase(@Param("email") String email);

    /** Active holders of a role, not counting one user. */
    @Query("""
            select count(distinct u) from TenantUser u join u.roles r
            where r.name = :roleName and u.id <> :except
              and u.status = com.pritam.saasbackend.tenantuser.domain.TenantUserStatus.ACTIVE
            """)
    long countOtherActiveHolders(@Param("roleName") String roleName, @Param("except") UUID except);

    @Query("select u.id from TenantUser u join u.roles r where r.id = :roleId")
    List<UUID> findIdsByRoleId(@Param("roleId") UUID roleId);

    /** The user's row is the mutex for everything about their sessions (see RefreshTokenService). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from TenantUser u where u.id = :id")
    Optional<TenantUser> findByIdForUpdate(@Param("id") UUID id);
}
