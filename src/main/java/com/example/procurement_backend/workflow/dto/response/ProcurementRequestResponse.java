package com.example.procurement_backend.workflow.dto.response;

import com.example.procurement_backend.workflow.domain.ProcurementRequest;
import com.example.procurement_backend.workflow.domain.WorkflowComment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

public record ProcurementRequestResponse(
        Long id,
        String reference,
        String title,
        String department,
        String requesterName,
        short phase,
        String status,
        BigDecimal estimatedTotal,
        boolean budgetAvailable,
        String budgetCode,
        String justification,
        LocalDate deadline,
        Instant createdAt,
        Instant updatedAt,
        List<ProcurementLineItemResponse> items,
        List<WorkflowCommentResponse> comments
) {
    public static ProcurementRequestResponse from(ProcurementRequest request) {
        return new ProcurementRequestResponse(
                request.getId(),
                request.getReference(),
                request.getTitle(),
                request.getDepartment().getName(),
                request.getRequester().getFullName(),
                request.getPhase(),
                request.getStatus(),
                request.getEstimatedTotal(),
                request.isBudgetAvailable(),
                request.getBudgetCode(),
                request.getJustification(),
                request.getDeadline(),
                request.getCreatedAt(),
                request.getUpdatedAt(),
                request.getItems().stream().map(ProcurementLineItemResponse::from).toList(),
                request.getComments().stream()
                        .sorted(Comparator
                                .comparing(
                                        WorkflowComment::getCreatedAt,
                                        Comparator.nullsLast(Comparator.reverseOrder())
                                )
                                .thenComparing(
                                        WorkflowComment::getId,
                                        Comparator.nullsLast(Comparator.reverseOrder())
                                ))
                        .map(WorkflowCommentResponse::from)
                        .toList()
        );
    }
}
