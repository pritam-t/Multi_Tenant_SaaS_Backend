package com.pritam.saasbackend.security.platform;

import com.pritam.saasbackend.support.Parallel;
import com.pritam.saasbackend.support.SmallPoolIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Login is public, so it must never hold one pool connection while waiting for another:
 * a handful of parallel failed logins would then stall the whole application.
 */
@SmallPoolIntegrationTest
class PlatformLoginPoolIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void parallelFailedLoginsDoNotExhaustThePool() throws Exception {
        List<Callable<Integer>> attempts = IntStream.range(0, 8)
                .<Callable<Integer>>mapToObj(i -> () -> mockMvc.perform(post("/platform/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"email": "ghost-%s@example.com", "password": "wrong-password-123"}
                                        """.formatted(UUID.randomUUID())))
                        .andReturn().getResponse().getStatus())
                .toList();

        assertThat(Parallel.run(attempts)).containsOnly(401);
    }
}
