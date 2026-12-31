package com.pritam.saasbackend.common.api;

import java.time.Duration;
import java.util.Optional;

/**
 * The one exception type for expected failures. The message is sent to the client,
 * so it must never contain internal details (SQL, schema names, stack traces).
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final Duration retryAfter;

    public ApiException(ErrorCode code) {
        this(code, code.defaultMessage());
    }

    public ApiException(ErrorCode code, String message) {
        this(code, message, null);
    }

    private ApiException(ErrorCode code, String message, Duration retryAfter) {
        super(message);
        this.code = code;
        this.retryAfter = retryAfter;
    }

    public static ApiException rateLimited(Duration retryAfter) {
        return new ApiException(ErrorCode.RATE_LIMITED, ErrorCode.RATE_LIMITED.defaultMessage(), retryAfter);
    }

    public ErrorCode code() {
        return code;
    }

    /** Value of the {@code Retry-After} header in whole seconds, rounded up so waiting it out is enough. */
    public Optional<Long> retryAfterSeconds() {
        return Optional.ofNullable(retryAfter).map(wait -> Math.max(1, wait.plusMillis(999).toSeconds()));
    }
}
