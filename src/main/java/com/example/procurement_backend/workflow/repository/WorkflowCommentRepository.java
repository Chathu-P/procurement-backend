package com.example.procurement_backend.workflow.repository;

import com.example.procurement_backend.workflow.domain.WorkflowComment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowCommentRepository extends JpaRepository<WorkflowComment, Long> {
}
