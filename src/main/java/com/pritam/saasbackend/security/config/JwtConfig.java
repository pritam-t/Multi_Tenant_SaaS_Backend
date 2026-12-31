package com.pritam.saasbackend.security.config;
import com.pritam.saasbackend.security.jwt.JwtProperties;
import com.pritam.saasbackend.security.session.application.RefreshTokenProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({JwtProperties.class, RefreshTokenProperties.class})
public class JwtConfig {
}
