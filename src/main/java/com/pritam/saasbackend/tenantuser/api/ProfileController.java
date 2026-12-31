package com.pritam.saasbackend.tenantuser.api;

import com.pritam.saasbackend.ratelimit.LoginRateLimiter;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import com.pritam.saasbackend.tenantuser.api.dto.ChangePasswordRequest;
import com.pritam.saasbackend.tenantuser.api.dto.ProfileResponse;
import com.pritam.saasbackend.tenantuser.api.dto.UpdateProfileRequest;
import com.pritam.saasbackend.tenantuser.application.ProfileService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/t/me")
public class ProfileController {

    private final ProfileService profileService;
    private final LoginRateLimiter rateLimiter;

    public ProfileController(ProfileService profileService, LoginRateLimiter rateLimiter) {
        this.profileService = profileService;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping
    public ProfileResponse get(@AuthenticationPrincipal TenantPrincipal principal) {
        return profileService.get(principal);
    }

    @PutMapping
    public ProfileResponse update(
            @AuthenticationPrincipal TenantPrincipal principal, @Valid @RequestBody UpdateProfileRequest request
    ) {
        return profileService.rename(principal, request.displayName());
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(
            @AuthenticationPrincipal TenantPrincipal principal, @Valid @RequestBody ChangePasswordRequest request
    ) {
        // A stolen access token must not be usable for guessing the password.
        rateLimiter.checkAccount("password:" + principal.tenantId() + ":" + principal.userId());
        profileService.changePassword(principal, request);
    }
}
