package com.pritam.saasbackend.security.platform.api;

import com.pritam.saasbackend.common.validation.Emails;
import com.pritam.saasbackend.ratelimit.LoginRateLimiter;
import com.pritam.saasbackend.security.platform.PlatformPrincipal;
import com.pritam.saasbackend.security.platform.api.dto.PlatformLoginRequest;
import com.pritam.saasbackend.security.platform.application.PlatformAuthService;
import com.pritam.saasbackend.security.session.api.dto.RefreshTokenRequest;
import com.pritam.saasbackend.security.session.api.dto.TokenResponse;
import com.pritam.saasbackend.security.session.application.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/platform/auth")
public class PlatformAuthController {

    private final PlatformAuthService platformAuthService;
    private final SessionService sessionService;
    private final LoginRateLimiter rateLimiter;

    public PlatformAuthController(
            PlatformAuthService platformAuthService, SessionService sessionService, LoginRateLimiter rateLimiter
    ) {
        this.platformAuthService = platformAuthService;
        this.sessionService = sessionService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody PlatformLoginRequest request, HttpServletRequest http) {
        rateLimiter.checkLogin(http.getRemoteAddr(), "platform:" + Emails.normalize(request.email()));
        return platformAuthService.login(request);
    }

    /** Always 204, also for a token that is unknown or not the caller's: nothing to learn from it. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        sessionService.logoutPlatformUser(principal, request.refreshToken());
    }
}
