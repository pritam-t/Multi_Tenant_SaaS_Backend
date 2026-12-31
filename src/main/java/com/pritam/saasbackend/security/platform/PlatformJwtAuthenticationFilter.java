package com.pritam.saasbackend.security.platform;

import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.security.jwt.AccessTokenClaims;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.jwt.TokenCutoff;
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
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Authenticates {@code /platform/**} requests from a platform access token.
 * <p>
 * Deliberately <b>not</b> a Spring bean: Spring Boot registers every {@code Filter} bean
 * as a servlet filter for all requests, which would run platform validation outside
 * the platform chain. {@code SecurityConfig} creates it for that chain only.
 * <p>
 * A token is accepted only if {@link JwtService#verifyPlatformAccessToken} accepts it
 * (platform key, audience and {@code typ}) <i>and</i> its subject is an existing,
 * active platform user. Authorities come from the database, never from the token.
 */
public class PlatformJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(PlatformJwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final PlatformUserRepository platformUserRepository;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    public PlatformJwtAuthenticationFilter(
            JwtService jwtService,
            PlatformUserRepository platformUserRepository,
            AuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.jwtService = jwtService;
        this.platformUserRepository = platformUserRepository;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String authorizationHeader = request.getHeader("Authorization");

        // No token: continue anonymously; the authorization rules decide (login is public).
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authorizationHeader.substring(BEARER_PREFIX.length());

        try {
            AccessTokenClaims claims = jwtService.verifyPlatformAccessToken(token);

            PlatformUser user = platformUserRepository.findById(claims.userId())
                    .filter(found -> found.getStatus() == PlatformUserStatus.ACTIVE)
                    .orElseThrow(() -> new BadCredentialsException("Unknown or inactive platform user"));

            if (TokenCutoff.isRevoked(claims, user.getTokensValidAfter())) {
                throw new BadCredentialsException("Token was issued before tokens_valid_after");
            }

            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    new PlatformPrincipal(user.getId(), user.getEmail()),
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getPlatformRole().name()))
            );
            SecurityContextHolder.getContext().setAuthentication(authentication);

        } catch (JwtException | BadCredentialsException exception) {
            // The reason stays in the log; the client only gets INVALID_TOKEN.
            log.debug("Rejected platform token on {}: {}", request.getRequestURI(), exception.getMessage());
            SecurityContextHolder.clearContext();
            authenticationEntryPoint.commence(request, response, new BadCredentialsException("Invalid platform token"));
            return;
        }

        filterChain.doFilter(request, response);
    }
}
