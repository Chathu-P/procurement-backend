package com.example.procurement_backend.workflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BudgetCheckRequest(
        @NotBlank @Size(max = 100) String budgetCode,
        @NotNull Boolean available
) {
}
