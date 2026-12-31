package com.pritam.saasbackend.security.tenant;

import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.common.api.ErrorResponseWriter;
import com.pritam.saasbackend.ratelimit.TenantRateLimiter;
import com.pritam.saasbackend.security.jwt.AccessTokenClaims;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.jwt.TokenCutoff;
import com.pritam.saasbackend.tenant.application.TenantRegistry;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import com.pritam.saasbackend.tenantuser.application.TenantUserAccess;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Authenticates {@code /t/**} requests and sets the {@link TenantContext} for exactly the duration
 * of the request.
 * <p>
 * The tenant comes from the signed {@code tid} claim and from nowhere else: no header, path or
 * body can change it (spec 8.4). Tenant status, user status and permissions are read server-side.
 * Only requests that pass all of this count against the tenant's request budget.
 * Not a Spring bean, for the same reason as the platform filter.
 */
public class TenantJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TenantJwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final TenantRegistry tenantRegistry;
    private final TenantUserAccess tenantUserAccess;
    private final TenantRateLimiter tenantRateLimiter;
    private final AuthenticationEntryPoint authenticationEntryPoint;
    private final ErrorResponseWriter errorResponseWriter;
    private final RequestMatcher login;

    public TenantJwtAuthenticationFilter(
            JwtService jwtService,
            TenantRegistry tenantRegistry,
            TenantUserAccess tenantUserAccess,
            TenantRateLimiter tenantRateLimiter,
            AuthenticationEntryPoint authenticationEntryPoint,
            ErrorResponseWriter errorResponseWriter,
            RequestMatcher login
    ) {
        this.jwtService = jwtService;
        this.tenantRegistry = tenantRegistry;
        this.tenantUserAccess = tenantUserAccess;
        this.tenantRateLimiter = tenantRateLimiter;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.errorResponseWriter = errorResponseWriter;
        this.login = login;
    }

    /** At login the slug names the tenant; an old token in the header must not interfere. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return login.matches(request);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain
    ) throws ServletException, IOException {

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        AccessTokenClaims claims;
        try {
            claims = jwtService.verifyTenantAccessToken(header.substring(BEARER_PREFIX.length()));
        } catch (JwtException exception) {
            reject(request, response, exception.getMessage());
            return;
        }

        TenantRegistry.Entry tenant = tenantRegistry.findById(claims.tenantId()).orElse(null);
        if (tenant == null) {
            reject(request, response, "Unknown tenant");
            return;
        }
        if (tenant.status() != TenantStatus.ACTIVE) {
            errorResponseWriter.write(request, response, tenant.status() == TenantStatus.SUSPENDED
                    ? ErrorCode.TENANT_SUSPENDED : ErrorCode.TENANT_UNAVAILABLE);
            return;
        }

        try (TenantContext.Scope ignored = TenantContext.open(tenant.context())) {
            TenantUserAccess.Access access = tenantUserAccess.find(claims.userId()).orElse(null);
            if (access == null || !access.active()) {
                reject(request, response, "Unknown or inactive tenant user");
                return;
            }
            if (TokenCutoff.isRevoked(claims, access.tokensValidAfter())) {
                reject(request, response, "Token was issued before tokens_valid_after");
                return;
            }
            // Last check on purpose: a refused token must not use up the tenant's budget.
            try {
                tenantRateLimiter.check(tenant.id());
            } catch (ApiException limited) {
                errorResponseWriter.write(request, response, limited);
                return;
            }

            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    new TenantPrincipal(claims.userId(), access.email(), tenant.id(), access.permissions()),
                    null,
                    access.permissions().stream().map(SimpleGrantedAuthority::new).toList()));

            filterChain.doFilter(request, response);
        }
    }

    /** The reason stays in the log; the client only gets INVALID_TOKEN. */
    private void reject(HttpServletRequest request, HttpServletResponse response, String reason)
            throws IOException, ServletException {
        log.debug("Rejected tenant token on {}: {}", request.getRequestURI(), reason);
        SecurityContextHolder.clearContext();
        authenticationEntryPoint.commence(request, response, new BadCredentialsException("Invalid tenant token"));
    }
}
