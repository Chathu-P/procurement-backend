package com.example.procurement_backend.workflow.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CreateProcurementRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 150) String department,
        @NotBlank String justification,
        @Size(max = 100) String budgetCode,
        LocalDate deadline,
        @NotEmpty List<@Valid Item> items
) {
    public record Item(
            @NotBlank @Size(max = 500) String description,
            @NotNull @DecimalMin("0.001") @Digits(integer = 11, fraction = 3) BigDecimal quantity,
            @NotBlank @Size(max = 50) String unit,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal estimatedUnitPrice,
            @NotBlank String specifications
    ) {
    }
}
