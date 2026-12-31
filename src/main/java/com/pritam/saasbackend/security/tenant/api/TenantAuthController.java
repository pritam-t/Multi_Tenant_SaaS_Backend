package com.pritam.saasbackend.security.tenant.api;

import com.pritam.saasbackend.security.session.api.dto.RefreshTokenRequest;
import com.pritam.saasbackend.security.session.api.dto.TokenResponse;
import com.pritam.saasbackend.security.session.application.SessionService;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import com.pritam.saasbackend.security.tenant.api.dto.TenantLoginRequest;
import com.pritam.saasbackend.security.tenant.application.TenantAuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TenantAuthController {

    private final TenantAuthService tenantAuthService;
    private final SessionService sessionService;

    public TenantAuthController(TenantAuthService tenantAuthService, SessionService sessionService) {
        this.tenantAuthService = tenantAuthService;
        this.sessionService = sessionService;
    }

    /** The only place where a client names a tenant. From here on the signed token does. */
    @PostMapping("/t/{tenantSlug}/auth/login")
    public TokenResponse login(@PathVariable String tenantSlug, @Valid @RequestBody TenantLoginRequest request) {
        return tenantAuthService.login(tenantSlug, request);
    }

    /** Always 204, also for a token that is unknown or not the caller's. */
    @PostMapping("/t/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            @AuthenticationPrincipal TenantPrincipal principal, @Valid @RequestBody RefreshTokenRequest request
    ) {
        sessionService.logoutTenantUser(principal, request.refreshToken());
    }
}
