package com.pritam.saasbackend.platformuser.persistence;

import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import org.springframework.data.jpa.repository.JpaRepository;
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

    @Query("select count(u) > 0 from PlatformUser u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoringCase(@Param("email") String email);
}
