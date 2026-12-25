package com.example.procurement_backend.auth.dto.response;

import com.example.procurement_backend.auth.domain.User;

import java.time.Instant;
import java.util.List;

public record UserResponse(
        Long id,
        String email,
        String fullName,
        String employeeNo,
        String designation,
        String phone,
        User.Status status,
        String statusReason,
        boolean mustChangePassword,
        DepartmentSummary department,
        RoleSummary role,
        List<String> permissions,
        Instant verifiedAt,
        Instant createdAt,
        Instant updatedAt,
        Long version
) {
    public record DepartmentSummary(Long id, String code, String name) {
    }

    public record RoleSummary(Long id, String code, String name) {
    }

    public static UserResponse from(User user, List<String> permissionCodes) {
        DepartmentSummary dept = user.getDepartment() == null
                ? null
                : new DepartmentSummary(
                        user.getDepartment().getId(),
                        user.getDepartment().getCode(),
                        user.getDepartment().getName());

        RoleSummary role = user.getRole() == null
                ? null
                : new RoleSummary(
                        user.getRole().getId(),
                        user.getRole().getCode(),
                        user.getRole().getName());

        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getEmployeeNo(),
                user.getDesignation(),
                user.getPhone(),
                user.getStatus(),
                user.getStatusReason(),
                user.isMustChangePassword(),
                dept,
                role,
                permissionCodes,
                user.getVerifiedAt(),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                user.getVersion()
        );
    }
}
