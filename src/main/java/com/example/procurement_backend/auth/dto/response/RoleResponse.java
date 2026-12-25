package com.example.procurement_backend.auth.dto.response;

import com.example.procurement_backend.auth.domain.Permission;
import com.example.procurement_backend.auth.domain.Role;

import java.util.List;

public record RoleResponse(
        Long id,
        String code,
        String name,
        String description,
        List<Long> permissionIds
) {
    public static RoleResponse from(Role role) {
        List<Long> permissionIds = role.getPermissions().stream()
                .map(Permission::getId)
                .sorted()
                .toList();

        return new RoleResponse(
                role.getId(),
                role.getCode(),
                role.getName(),
                role.getDescription(),
                permissionIds
        );
    }
}
