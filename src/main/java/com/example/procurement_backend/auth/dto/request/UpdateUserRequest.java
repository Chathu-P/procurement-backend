package com.example.procurement_backend.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(

        @NotBlank(message = "Full name is required")
        @Size(max = 150, message = "Full name must not exceed 150 characters")
        String fullName,

        @Size(max = 100, message = "Designation must not exceed 100 characters")
        String designation,

        Long departmentId,

        Long roleId,

        @Size(max = 30, message = "Phone must not exceed 30 characters")
        String phone
) {
}
