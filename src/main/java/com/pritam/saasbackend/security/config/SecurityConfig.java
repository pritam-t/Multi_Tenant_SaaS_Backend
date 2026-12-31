package com.pritam.saasbackend.security.config;

import com.pritam.saasbackend.common.api.ErrorResponseWriter;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import com.pritam.saasbackend.security.tenant.TenantJwtAuthenticationFilter;
import com.pritam.saasbackend.tenant.application.TenantRegistry;
import com.pritam.saasbackend.tenantuser.application.TenantUserAccess;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.ratelimit.TenantRateLimiter;
import com.pritam.saasbackend.security.jwt.JwtAccessDeniedHandler;
import com.pritam.saasbackend.security.jwt.JwtAuthenticationEntryPoint;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.platform.PlatformJwtAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * One chain per realm, plus a deny-all fallback (spec 8.3).
 * <ul>
 *   <li>{@code /platform/**}: platform tokens only; everything except login needs {@code ROLE_SUPER_ADMIN}.</li>
 *   <li>{@code /t/**}: tenant tokens only; everything except login needs a logged-in tenant user.
 *       What that user may do is decided per endpoint with {@code @PreAuthorize}.</li>
 *   <li>{@code /auth/refresh}: public for both realms; the refresh token is the credential.</li>
 *   <li>{@code /actuator/**}: health is public (without details), the rest is for SUPER_ADMIN.</li>
 *   <li>Anything else: denied, so a new endpoint is never public by accident.</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationEntryPoint authenticationEntryPoint;
    private final JwtAccessDeniedHandler accessDeniedHandler;

    public SecurityConfig(
            JwtAuthenticationEntryPoint authenticationEntryPoint,
            JwtAccessDeniedHandler accessDeniedHandler
    ) {
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain platformSecurityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            PlatformUserRepository platformUserRepository
    ) throws Exception {

        // Created here, not as a bean, so it is never registered as a global servlet filter.
        PlatformJwtAuthenticationFilter platformJwtFilter =
                new PlatformJwtAuthenticationFilter(jwtService, platformUserRepository, authenticationEntryPoint);

        statelessApi(http)
                .securityMatcher("/platform/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/platform/auth/login").permitAll()
                        .anyRequest().hasRole("SUPER_ADMIN")
                )
                .addFilterBefore(platformJwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain tenantSecurityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            TenantRegistry tenantRegistry,
            TenantUserAccess tenantUserAccess,
            TenantRateLimiter tenantRateLimiter,
            ErrorResponseWriter errorResponseWriter
    ) throws Exception {

        RequestMatcher login =
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/t/{tenantSlug}/auth/login");

        // Created here, not as a bean, for the same reason as the platform filter.
        TenantJwtAuthenticationFilter tenantJwtFilter = new TenantJwtAuthenticationFilter(
                jwtService, tenantRegistry, tenantUserAccess, tenantRateLimiter,
                authenticationEntryPoint, errorResponseWriter, login);

        statelessApi(http)
                .securityMatcher("/t/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(login).permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(tenantJwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    @Order(4)
    public SecurityFilterChain actuatorSecurityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            PlatformUserRepository platformUserRepository
    ) throws Exception {

        statelessApi(http)
                .securityMatcher("/actuator/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().hasRole("SUPER_ADMIN")
                )
                .addFilterBefore(
                        new PlatformJwtAuthenticationFilter(
                                jwtService, platformUserRepository, authenticationEntryPoint),
                        UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    @Order(3)
    public SecurityFilterChain refreshSecurityFilterChain(HttpSecurity http) throws Exception {

        statelessApi(http)
                .securityMatcher("/auth/refresh")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/auth/refresh").permitAll()
                        .anyRequest().denyAll()
                );

        return http.build();
    }

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public SecurityFilterChain fallbackSecurityFilterChain(HttpSecurity http) throws Exception {

        statelessApi(http)
                .authorizeHttpRequests(auth -> auth
                        // Error dispatches must keep their real status instead of becoming 401.
                        .requestMatchers("/error").permitAll()
                        .anyRequest().denyAll()
                );

        return http.build();
    }

    private HttpSecurity statelessApi(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                );
    }
}
