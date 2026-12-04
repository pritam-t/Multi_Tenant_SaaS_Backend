package com.pritam.saasbackend.security.platform.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.security.jwt.JwtProperties;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.platform.api.dto.PlatformLoginRequest;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure logic: an unknown email must still pay for a BCrypt comparison, so response
 * time does not reveal whether the account exists. (The integration tests cover the
 * observable behaviour; this pins the mechanism.)
 */
class PlatformAuthServiceTest {

    private static final String DUMMY_HASH = "$2a$10$dummy.hash.for.unknown.users.................";

    @Test
    void unknownEmailStillComparesAgainstDummyHash() {
        PlatformUserRepository repository = mock(PlatformUserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        when(passwordEncoder.encode(anyString())).thenReturn(DUMMY_HASH);
        when(repository.findByEmailIgnoringCase("ghost@example.com")).thenReturn(Optional.empty());

        PlatformAuthService service = new PlatformAuthService(
                repository,
                passwordEncoder,
                mock(JwtService.class),
                new JwtProperties("saas-backend", Duration.ofMinutes(15), "p".repeat(32), "t".repeat(32)),
                mock(AuditService.class));

        assertThatThrownBy(() -> service.login(new PlatformLoginRequest("ghost@example.com", "some-password")))
                .isInstanceOf(ApiException.class)
                .extracting(exception -> ((ApiException) exception).code())
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);

        verify(passwordEncoder).matches("some-password", DUMMY_HASH);
    }
}
