package com.example.procurement_backend.workflow.dto.response;

import com.example.procurement_backend.workflow.domain.ProcurementLineItem;

import java.math.BigDecimal;

public record ProcurementLineItemResponse(
        Long id,
        String description,
        BigDecimal quantity,
        String unit,
        BigDecimal estimatedUnitPrice,
        String specifications
) {
    public static ProcurementLineItemResponse from(ProcurementLineItem item) {
        return new ProcurementLineItemResponse(
                item.getId(),
                item.getDescription(),
                item.getQuantity(),
                item.getUnit(),
                item.getEstimatedUnitPrice(),
                item.getSpecifications()
        );
    }
}
