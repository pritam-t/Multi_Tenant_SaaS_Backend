package com.pritam.saasbackend.platformuser.persistence;

import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PlatformUserRepository
        extends JpaRepository<PlatformUser, UUID> {

    // lower(), not a derived "IgnoreCase" query (which uses upper()), so it matches
    // the uk_platform_users_email_lower index.
    @Query("select u from PlatformUser u where lower(u.email) = lower(:email)")
    Optional<PlatformUser> findByEmailIgnoringCase(@Param("email") String email);

    /** The user's row is the mutex for everything about their sessions (see RefreshTokenService). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from PlatformUser u where u.id = :id")
    Optional<PlatformUser> findByIdForUpdate(@Param("id") UUID id);

    @Query("select count(u) > 0 from PlatformUser u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoringCase(@Param("email") String email);
}
