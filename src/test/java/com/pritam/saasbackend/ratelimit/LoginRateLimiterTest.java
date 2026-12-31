package com.pritam.saasbackend.ratelimit;

import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class LoginRateLimiterTest {

    private final LoginRateLimiter limiter =
            new LoginRateLimiter(new RateLimitProperties(3, 2, Duration.ofMinutes(1)));

    @Test
    void oneAddressIsLimitedAcrossAccounts() {
        limiter.checkLogin("10.0.0.1", "a");
        limiter.checkLogin("10.0.0.1", "b");
        limiter.checkLogin("10.0.0.1", "c");

        ApiException rejected =
                catchThrowableOfType(ApiException.class, () -> limiter.checkLogin("10.0.0.1", "d"));

        assertThat(rejected.code()).isEqualTo(ErrorCode.RATE_LIMITED);
        // 3 per minute means one new attempt every 20 seconds.
        assertThat(rejected.retryAfterSeconds().orElseThrow()).isBetween(15L, 20L);
        assertThatCode(() -> limiter.checkLogin("10.0.0.2", "d")).doesNotThrowAnyException();
    }

    @Test
    void oneAccountIsLimitedAcrossAddresses() {
        limiter.checkLogin("10.0.1.1", "victim");
        limiter.checkLogin("10.0.1.2", "victim");

        assertThat(catchThrowableOfType(ApiException.class, () -> limiter.checkLogin("10.0.1.3", "victim")).code())
                .isEqualTo(ErrorCode.RATE_LIMITED);
        assertThatCode(() -> limiter.checkLogin("10.0.1.3", "somebody-else")).doesNotThrowAnyException();
    }

    @Test
    void attemptsBecomeAvailableAgain() throws Exception {
        LoginRateLimiter fast = new LoginRateLimiter(new RateLimitProperties(1, 1, Duration.ofMillis(200)));
        fast.checkLogin("10.0.2.1", "a");
        assertThat(catchThrowableOfType(ApiException.class, () -> fast.checkLogin("10.0.2.1", "a"))).isNotNull();

        Thread.sleep(300);

        assertThatCode(() -> fast.checkLogin("10.0.2.1", "a")).doesNotThrowAnyException();
    }

    @Test
    void meaninglessSettingsFailAtStartup() {
        assertThatIllegalArgumentException().isThrownBy(() -> new RateLimitProperties(0, 1, Duration.ofMinutes(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new RateLimitProperties(1, 1, Duration.ZERO));
    }
}
