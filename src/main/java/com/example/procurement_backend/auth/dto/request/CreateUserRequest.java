package com.example.procurement_backend.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

public record CreateUserRequest(

        @NotBlank(message = "Email is required")
        @Email(message = "Email must be a valid email address")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @NotBlank(message = "Full name is required")
        @Size(max = 150, message = "Full name must not exceed 150 characters")
        String fullName,

        @NotBlank(message = "Employee number is required")
        @Size(max = 50, message = "Employee number must not exceed 50 characters")
        String employeeNo,

        @NotBlank(message = "Designation is required")
        @Size(max = 100, message = "Designation must not exceed 100 characters")
        String designation,
        
        @NotNull(message = "Department is required")
        Long departmentId,

        @NotNull(message = "Role is required")
        Long roleId,

        @NotBlank(message = "Phone Number is required")
        @Size(max = 30, message = "Phone Number must not exceed 30 characters")
        String phone,

        @NotEmpty(message = "At least one permission must be selected")
        Set<Long> permissionIds
) {
}
