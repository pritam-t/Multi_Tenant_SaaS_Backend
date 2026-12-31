package com.pritam.saasbackend.tenantuser.api.dto;

import com.pritam.saasbackend.tenantuser.domain.TenantUserStatus;
import jakarta.validation.constraints.NotNull;

public record ChangeUserStatusRequest(@NotNull TenantUserStatus status) {
}
