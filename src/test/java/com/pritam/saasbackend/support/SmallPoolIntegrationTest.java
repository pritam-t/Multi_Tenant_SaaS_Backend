package com.pritam.saasbackend.support;

import org.springframework.test.context.TestPropertySource;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@link IntegrationTest} with a connection pool of two. Any code path that needs a second
 * connection while holding one, or that returns a dirty connection to the pool, shows up here
 * under parallel load. A separate context, so it also gets its own database container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@IntegrationTest
@TestPropertySource(properties = {
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.connection-timeout=5000"
})
public @interface SmallPoolIntegrationTest {
}
