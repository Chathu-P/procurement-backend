package com.example.procurement_backend.workflow.dto.response;

import com.example.procurement_backend.workflow.domain.WorkflowComment;

import java.time.Instant;

public record WorkflowCommentResponse(
        Long id,
        String authorName,
        String authorRole,
        Instant timestamp,
        String message,
        WorkflowComment.Type type
) {
    public static WorkflowCommentResponse from(WorkflowComment comment) {
        return new WorkflowCommentResponse(
                comment.getId(),
                comment.getAuthorName(),
                comment.getAuthorRole(),
                comment.getCreatedAt(),
                comment.getMessage(),
                comment.getType()
        );
    }
}
