package com.pritam.saasbackend.common.api;

import org.springframework.http.HttpStatus;

/**
 * Stable, client-facing error codes. The default messages are generic on purpose:
 * they never carry exception text, SQL, schema names or stack traces.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Request validation failed"),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Malformed request"),
    UNKNOWN_PERMISSION(HttpStatus.BAD_REQUEST, "The role contains a permission that does not exist"),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "Authentication is required"),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid or expired token"),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid email or password"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Access is denied"),
    PRIVILEGE_ESCALATION(HttpStatus.FORBIDDEN, "This needs permissions you do not have yourself"),
    TENANT_SUSPENDED(HttpStatus.FORBIDDEN, "This tenant is suspended"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
    DATA_CONFLICT(HttpStatus.CONFLICT, "The request conflicts with existing data"),
    TENANT_SLUG_TAKEN(HttpStatus.CONFLICT, "A tenant with this slug already exists"),
    TENANT_STATE_CONFLICT(HttpStatus.CONFLICT, "The tenant is in the wrong state for this operation"),
    EMAIL_TAKEN(HttpStatus.CONFLICT, "A user with this email already exists"),
    ROLE_NAME_TAKEN(HttpStatus.CONFLICT, "A role with this name already exists"),
    ROLE_IN_USE(HttpStatus.CONFLICT, "The role is still assigned to users"),
    SYSTEM_ROLE_IMMUTABLE(HttpStatus.CONFLICT, "System roles cannot be changed or deleted"),
    LAST_TENANT_ADMIN(HttpStatus.CONFLICT, "The tenant must keep at least one active administrator"),
    SELF_ACTION_FORBIDDEN(HttpStatus.CONFLICT, "You cannot do this to your own account"),
    REQUEST_REJECTED(HttpStatus.BAD_REQUEST, "The request was rejected"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests; try again later"),
    TENANT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "This tenant is temporarily unavailable"),
    PROVISIONING_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Tenant provisioning failed; it can be retried"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
