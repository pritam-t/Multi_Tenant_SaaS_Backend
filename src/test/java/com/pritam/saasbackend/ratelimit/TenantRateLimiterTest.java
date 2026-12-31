package com.pritam.saasbackend.ratelimit;

import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.support.Parallel;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class TenantRateLimiterTest {

    private final UUID tenant = UUID.randomUUID();

    @Test
    void eachTenantHasItsOwnBudget() {
        TenantRateLimiter limiter = limiter(2, Duration.ofMinutes(1));
        limiter.check(tenant);
        limiter.check(tenant);

        ApiException rejected = catchThrowableOfType(ApiException.class, () -> limiter.check(tenant));

        assertThat(rejected.code()).isEqualTo(ErrorCode.RATE_LIMITED);
        // 2 per minute means one new request every 30 seconds.
        assertThat(rejected.retryAfterSeconds().orElseThrow()).isBetween(25L, 30L);
        assertThatCode(() -> limiter.check(UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void parallelRequestsNeverGetMoreThanTheBudget() throws Exception {
        TenantRateLimiter limiter = limiter(100, Duration.ofHours(10));
        Callable<Integer> fiftyRequests = () -> {
            int accepted = 0;
            for (int i = 0; i < 50; i++) {
                if (catchThrowableOfType(ApiException.class, () -> limiter.check(tenant)) == null) {
                    accepted++;
                }
            }
            return accepted;
        };

        int accepted = Parallel.run(Collections.nCopies(8, fiftyRequests)).stream().mapToInt(Integer::intValue).sum();

        assertThat(accepted).isEqualTo(100);
    }

    @Test
    void theBudgetRefills() throws Exception {
        TenantRateLimiter limiter = limiter(1, Duration.ofMillis(200));
        limiter.check(tenant);
        assertThat(catchThrowableOfType(ApiException.class, () -> limiter.check(tenant))).isNotNull();

        Thread.sleep(300);

        assertThatCode(() -> limiter.check(tenant)).doesNotThrowAnyException();
    }

    @Test
    void meaninglessSettingsFailAtStartup() {
        assertThatIllegalArgumentException().isThrownBy(() -> limiter(0, Duration.ofMinutes(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter(1, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter(1, null));
    }

    private static TenantRateLimiter limiter(int requests, Duration window) {
        return new TenantRateLimiter(new TenantRateLimitProperties(requests, window));
    }
}
