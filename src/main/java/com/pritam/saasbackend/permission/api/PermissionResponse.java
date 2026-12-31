package com.pritam.saasbackend.permission.api;

import com.pritam.saasbackend.permission.domain.Permission;

public record PermissionResponse(String code, String description) {

    static PermissionResponse of(Permission permission) {
        return new PermissionResponse(permission.getCode(), permission.getDescription());
    }
}
