package com.example.procurement_backend.workflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
        @NotNull Decision decision,
        @NotBlank @Size(max = 2000) String comment
) {
    public enum Decision {
        APPROVE,
        REJECT,
        RECALL
    }
}
