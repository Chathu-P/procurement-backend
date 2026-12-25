package com.example.procurement_backend.auth.dto.response;

import com.example.procurement_backend.auth.domain.Permission;

public record PermissionResponse(
        Long id,
        String code,
        String module,
        String description
) {
    public static PermissionResponse from(Permission permission) {
        return new PermissionResponse(
                permission.getId(),
                permission.getCode(),
                permission.getModule(),
                permission.getDescription()
        );
    }
}
