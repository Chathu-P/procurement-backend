package com.example.procurement_backend.workflow.service;

import com.example.procurement_backend.auth.domain.Department;
import com.example.procurement_backend.auth.domain.User;
import com.example.procurement_backend.auth.repository.DepartmentRepository;
import com.example.procurement_backend.auth.repository.UserRepository;
import com.example.procurement_backend.common.audit.AuditContext;
import com.example.procurement_backend.workflow.domain.ProcurementRequest;
import com.example.procurement_backend.workflow.dto.request.BudgetCheckRequest;
import com.example.procurement_backend.workflow.dto.request.CreateProcurementRequest;
import com.example.procurement_backend.workflow.dto.request.ReviewRequest;
import com.example.procurement_backend.workflow.repository.ProcurementRequestRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Year;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkflowServiceTest {

    @Mock
    private ProcurementRequestRepository requestRepository;
    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuditContext auditContext;
    @Mock
    private EntityManager entityManager;

    private WorkflowService workflowService;
    private User actor;
    private Department department;

    @BeforeEach
    void setUp() {
        workflowService = new WorkflowService(
                requestRepository,
                departmentRepository,
                userRepository,
                auditContext,
                entityManager
        );
        actor = new User("applicant@university.edu", "Applicant", "EMP-1");
        actor.setId(7L);
        department = new Department("ET", "Engineering Technology", "Faculty of Technological Studies");
        department.setId(3L);
        when(userRepository.findById(7L)).thenReturn(Optional.of(actor));
        doNothing().when(entityManager).refresh(any());
    }

    @Test
    void createRequestCalculatesTotalAndStartsPhaseTwoWithAuditTimeline() {
        when(departmentRepository.findByNameIgnoreCaseAndActiveTrue("Engineering Technology"))
                .thenReturn(Optional.of(department));
        when(requestRepository.findMaximumReferenceNumber(any())).thenReturn(0);
        when(requestRepository.saveAndFlush(any(ProcurementRequest.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateProcurementRequest input = new CreateProcurementRequest(
                "Lab equipment",
                "Engineering Technology",
                "Replace essential lab equipment.",
                null,
                null,
                List.of(
                        new CreateProcurementRequest.Item(
                                "Projector", new BigDecimal("2"), "units",
                                new BigDecimal("125.50"), "1080p"
                        ),
                        new CreateProcurementRequest.Item(
                                "Cable", new BigDecimal("3"), "units",
                                new BigDecimal("4.25"), "HDMI"
                        )
                )
        );

        workflowService.createRequest(input, actor.getId(), "127.0.0.1");

        ArgumentCaptor<ProcurementRequest> captor = ArgumentCaptor.forClass(ProcurementRequest.class);
        verify(requestRepository).saveAndFlush(captor.capture());
        ProcurementRequest created = captor.getValue();
        assertEquals("PR-" + Year.now().getValue() + "-001", created.getReference());
        assertEquals(2, created.getPhase());
        assertEquals("Awaiting Review", created.getStatus());
        assertEquals(new BigDecimal("263.75"), created.getEstimatedTotal());
        assertFalse(created.isBudgetAvailable());
        assertEquals(2, created.getItems().size());
        assertEquals(1, created.getComments().size());
        assertEquals("SYSTEM", created.getComments().get(0).getType().name());
    }

    @Test
    void recallLocksOriginalRequestAndRequiresTheRecallPermission() {
        ProcurementRequest request = awaitingReviewRequest();
        when(requestRepository.findById(22L)).thenReturn(Optional.of(request));
        when(requestRepository.saveAndFlush(request)).thenReturn(request);

        assertThrows(AccessDeniedException.class, () -> workflowService.reviewRequest(
                22L,
                new ReviewRequest(ReviewRequest.Decision.APPROVE, "Approved"),
                actor.getId(),
                Set.of("REQUEST_RECALL"),
                "127.0.0.1"
        ));

        workflowService.reviewRequest(
                22L,
                new ReviewRequest(ReviewRequest.Decision.RECALL, "Add missing specifications."),
                actor.getId(),
                Set.of("REQUEST_RECALL"),
                "127.0.0.1"
        );

        assertEquals(1, request.getPhase());
        assertEquals("Recalled", request.getStatus());
        assertEquals(1, request.getComments().size());
        assertEquals(
                "Recalled: Add missing specifications. The request stays locked; submit the corrections as a new application.",
                request.getComments().get(0).getMessage()
        );
    }

    @Test
    void budgetChecksPersistAvailabilityAndACommentForEachVote() {
        ProcurementRequest request = awaitingReviewRequest();
        when(requestRepository.findById(30L)).thenReturn(Optional.of(request));
        when(requestRepository.saveAndFlush(request)).thenReturn(request);

        workflowService.checkBudget(
                30L,
                new BudgetCheckRequest("ENG-2026-01", true),
                actor.getId(),
                "127.0.0.1"
        );
        workflowService.checkBudget(
                30L,
                new BudgetCheckRequest("ENG-2026-01", false),
                actor.getId(),
                "127.0.0.1"
        );

        assertFalse(request.isBudgetAvailable());
        assertEquals(2, request.getComments().size());
        assertEquals("Budget unavailable under budget vote ENG-2026-01.", request.getComments().get(1).getMessage());
    }

    @Test
    void approvalAndRejectionRecordTheRequiredStates() {
        ProcurementRequest approved = awaitingReviewRequest();
        ProcurementRequest rejected = awaitingReviewRequest();
        when(requestRepository.findById(40L)).thenReturn(Optional.of(approved));
        when(requestRepository.findById(41L)).thenReturn(Optional.of(rejected));
        when(requestRepository.saveAndFlush(any(ProcurementRequest.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        workflowService.reviewRequest(
                40L,
                new ReviewRequest(ReviewRequest.Decision.APPROVE, "Approved by the committee."),
                actor.getId(),
                Set.of("COMMITTEE_DECIDE"),
                "127.0.0.1"
        );
        workflowService.reviewRequest(
                41L,
                new ReviewRequest(ReviewRequest.Decision.REJECT, "Insufficient justification."),
                actor.getId(),
                Set.of("COMMITTEE_DECIDE"),
                "127.0.0.1"
        );

        assertEquals(3, approved.getPhase());
        assertEquals("Quotations Open", approved.getStatus());
        assertEquals(2, rejected.getPhase());
        assertEquals("Rejected", rejected.getStatus());
    }

    private ProcurementRequest awaitingReviewRequest() {
        ProcurementRequest request = new ProcurementRequest();
        request.setPhase((short) 2);
        request.setStatus("Awaiting Review");
        request.setDepartment(department);
        request.setRequester(actor);
        request.setEstimatedTotal(BigDecimal.ZERO);
        return request;
    }
}
