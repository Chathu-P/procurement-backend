package com.example.procurement_backend.supplier.dto.request;

import jakarta.validation.constraints.NotNull;

public record UpdateSupplierStatusRequest(
        @NotNull(message = "Active status is required")
        Boolean active
) {
}
