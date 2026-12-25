package com.example.procurement_backend.auth.dto.request;

import com.example.procurement_backend.auth.domain.User;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateUserStatusRequest(

        @NotNull(message = "Status is required")
        User.Status status,

        @Size(max = 500, message = "Status reason must not exceed 500 characters")
        String statusReason
) {
}
