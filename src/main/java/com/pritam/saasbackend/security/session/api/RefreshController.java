package com.pritam.saasbackend.security.session.api;

import com.pritam.saasbackend.security.session.api.dto.RefreshTokenRequest;
import com.pritam.saasbackend.security.session.api.dto.TokenResponse;
import com.pritam.saasbackend.security.session.application.SessionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RefreshController {

    private final SessionService sessionService;

    public RefreshController(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    /** Both realms: the stored token knows which user, and which tenant, it belongs to. */
    @PostMapping("/auth/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return sessionService.refresh(request.refreshToken());
    }
}
