package com.example.procurement_backend.workflow.service;

import com.example.procurement_backend.auth.domain.Department;
import com.example.procurement_backend.auth.domain.Role;
import com.example.procurement_backend.auth.domain.User;
import com.example.procurement_backend.auth.repository.DepartmentRepository;
import com.example.procurement_backend.auth.repository.UserRepository;
import com.example.procurement_backend.common.audit.AuditContext;
import com.example.procurement_backend.common.exception.ConflictException;
import com.example.procurement_backend.workflow.domain.ProcurementLineItem;
import com.example.procurement_backend.workflow.domain.ProcurementRequest;
import com.example.procurement_backend.workflow.domain.WorkflowComment;
import com.example.procurement_backend.workflow.dto.request.BudgetCheckRequest;
import com.example.procurement_backend.workflow.dto.request.CreateProcurementRequest;
import com.example.procurement_backend.workflow.dto.request.ReviewRequest;
import com.example.procurement_backend.workflow.dto.response.ProcurementRequestResponse;
import com.example.procurement_backend.workflow.repository.ProcurementRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class WorkflowService {

    private static final String AWAITING_REVIEW = "Awaiting Review";

    private final ProcurementRequestRepository requestRepository;
    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;
    private final AuditContext auditContext;
    private final EntityManager entityManager;

    public WorkflowService(
            ProcurementRequestRepository requestRepository,
            DepartmentRepository departmentRepository,
            UserRepository userRepository,
            AuditContext auditContext,
            EntityManager entityManager
    ) {
        this.requestRepository = requestRepository;
        this.departmentRepository = departmentRepository;
        this.userRepository = userRepository;
        this.auditContext = auditContext;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<ProcurementRequestResponse> listRequests(Long actorId, Set<String> permissions) {
        User actor = findUser(actorId);
        String faculty = actor.getDepartment() == null ? null : actor.getDepartment().getFaculty();
        Long departmentId = actor.getDepartment() == null ? null : actor.getDepartment().getId();

        Specification<ProcurementRequest> visibility = (root, query, cb) -> {
            if (permissions.contains("REQUEST_VIEW_ALL")) {
                return cb.conjunction();
            }

            List<Predicate> filters = new ArrayList<>();
            if (permissions.contains("PROCUREMENT_VIEW_FACULTY") && faculty != null) {
                filters.add(cb.equal(root.join("department").get("faculty"), faculty));
            }
            if (permissions.contains("PROCUREMENT_VIEW_DEPARTMENT") && departmentId != null) {
                filters.add(cb.equal(root.get("department").get("id"), departmentId));
            }
            if (permissions.contains("REQUEST_VIEW_OWN")) {
                filters.add(cb.equal(root.get("requester").get("id"), actorId));
            }
            return filters.isEmpty() ? cb.disjunction() : cb.or(filters.toArray(Predicate[]::new));
        };

        return requestRepository.findAll(
                        visibility,
                        Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
                ).stream()
                .map(ProcurementRequestResponse::from)
                .toList();
    }

    @Transactional
    public ProcurementRequestResponse createRequest(
            CreateProcurementRequest input,
            Long actorId,
            String clientIp
    ) {
        User actor = findUser(actorId);
        Department department = departmentRepository.findByNameIgnoreCaseAndActiveTrue(input.department().trim())
                .orElseThrow(() -> new IllegalArgumentException("Select an active university department."));

        auditContext.setActor(actorId, clientIp);
        ProcurementRequest request = new ProcurementRequest();
        request.setReference(nextReference());
        request.setTitle(input.title().trim());
        request.setDepartment(department);
        request.setRequester(actor);
        request.setPhase((short) 2);
        request.setStatus(AWAITING_REVIEW);
        request.setBudgetCode(trimToNull(input.budgetCode()));
        request.setBudgetAvailable(false);
        request.setJustification(input.justification().trim());
        request.setDeadline(input.deadline());

        BigDecimal estimatedTotal = BigDecimal.ZERO;
        for (CreateProcurementRequest.Item inputItem : input.items()) {
            ProcurementLineItem item = new ProcurementLineItem();
            item.setDescription(inputItem.description().trim());
            item.setQuantity(inputItem.quantity());
            item.setUnit(inputItem.unit().trim());
            item.setEstimatedUnitPrice(inputItem.estimatedUnitPrice());
            item.setSpecifications(inputItem.specifications().trim());
            request.addItem(item);
            estimatedTotal = estimatedTotal.add(inputItem.quantity().multiply(inputItem.estimatedUnitPrice()));
        }
        request.setEstimatedTotal(estimatedTotal.setScale(2, RoundingMode.HALF_UP));
        request.addComment(systemComment(
                actor,
                "Procurement request submitted for review and budget verification."
        ));

        ProcurementRequest saved = requestRepository.saveAndFlush(request);
        refreshGeneratedValues(saved);
        return ProcurementRequestResponse.from(saved);
    }

    @Transactional
    public ProcurementRequestResponse checkBudget(
            Long requestId,
            BudgetCheckRequest input,
            Long actorId,
            String clientIp
    ) {
        auditContext.setActor(actorId, clientIp);
        ProcurementRequest request = findRequest(requestId);
        ensureAwaitingReview(request);
        request.setBudgetCode(input.budgetCode().trim());
        request.setBudgetAvailable(input.available());
        request.addComment(systemComment(
                findUser(actorId),
                (input.available() ? "Budget availability confirmed" : "Budget unavailable")
                        + " under budget vote " + input.budgetCode().trim() + "."
        ));

        ProcurementRequest saved = requestRepository.saveAndFlush(request);
        refreshGeneratedValues(saved);
        return ProcurementRequestResponse.from(saved);
    }

    @Transactional
    public ProcurementRequestResponse reviewRequest(
            Long requestId,
            ReviewRequest input,
            Long actorId,
            Set<String> permissions,
            String clientIp
    ) {
        String requiredPermission = input.decision() == ReviewRequest.Decision.RECALL
                ? "REQUEST_RECALL"
                : "COMMITTEE_DECIDE";
        if (!permissions.contains(requiredPermission)) {
            throw new AccessDeniedException("You do not have permission to make this review decision.");
        }

        auditContext.setActor(actorId, clientIp);
        ProcurementRequest request = findRequest(requestId);
        ensureAwaitingReview(request);

        switch (input.decision()) {
            case APPROVE -> {
                request.setPhase((short) 3);
                request.setStatus("Quotations Open");
            }
            case REJECT -> request.setStatus("Rejected");
            case RECALL -> {
                request.setPhase((short) 1);
                request.setStatus("Recalled");
            }
        }
        String message = input.decision() == ReviewRequest.Decision.RECALL
                ? "Recalled: " + input.comment().trim()
                        + " The request stays locked; submit the corrections as a new application."
                : input.decision() + ": " + input.comment().trim();
        request.addComment(systemComment(findUser(actorId), message));

        ProcurementRequest saved = requestRepository.saveAndFlush(request);
        refreshGeneratedValues(saved);
        return ProcurementRequestResponse.from(saved);
    }

    private String nextReference() {
        String prefix = "PR-" + Year.now().getValue() + "-";
        requestRepository.lockReferenceGeneration("procurement-request-reference-" + prefix);
        int nextNumber = requestRepository.findMaximumReferenceNumber(prefix) + 1;
        return prefix + String.format(Locale.ROOT, "%03d", nextNumber);
    }

    private User findUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("User not found: " + id));
    }

    private ProcurementRequest findRequest(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Procurement request not found: " + id));
    }

    private void ensureAwaitingReview(ProcurementRequest request) {
        if (request.getPhase() != 2 || !AWAITING_REVIEW.equals(request.getStatus())) {
            throw new ConflictException(
                    "Only requests awaiting Phase 2 review can be budget-checked or reviewed."
            );
        }
    }

    private WorkflowComment systemComment(User actor, String message) {
        WorkflowComment comment = new WorkflowComment();
        comment.setAuthor(actor);
        comment.setAuthorName(actor.getFullName());
        Role role = actor.getRole();
        comment.setAuthorRole(role == null ? "University Staff" : role.getName());
        comment.setMessage(message);
        comment.setType(WorkflowComment.Type.SYSTEM);
        return comment;
    }

    private void refreshGeneratedValues(ProcurementRequest request) {
        entityManager.refresh(request);
        request.getComments().forEach(entityManager::refresh);
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
