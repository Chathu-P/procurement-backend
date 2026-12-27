package com.example.procurement_backend.workflow.api;

import com.example.procurement_backend.auth.security.CustomUserDetails;
import com.example.procurement_backend.workflow.dto.request.BudgetCheckRequest;
import com.example.procurement_backend.workflow.dto.request.CreateProcurementRequest;
import com.example.procurement_backend.workflow.dto.request.ReviewRequest;
import com.example.procurement_backend.workflow.dto.response.ProcurementRequestResponse;
import com.example.procurement_backend.workflow.service.WorkflowService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/workflow/requests")
public class WorkflowRequestController {

    private final WorkflowService workflowService;

    public WorkflowRequestController(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<ProcurementRequestResponse>> listRequests(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(workflowService.listRequests(currentUser.getUserId(), permissions(currentUser)));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('REQUEST_CREATE')")
    public ResponseEntity<ProcurementRequestResponse> createRequest(
            @Valid @RequestBody CreateProcurementRequest input,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest request
    ) {
        ProcurementRequestResponse created = workflowService.createRequest(
                input, currentUser.getUserId(), request.getRemoteAddr()
        );
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PostMapping("/{id}/budget")
    @PreAuthorize("hasAuthority('BUDGET_CHECK')")
    public ResponseEntity<ProcurementRequestResponse> checkBudget(
            @PathVariable Long id,
            @Valid @RequestBody BudgetCheckRequest input,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(workflowService.checkBudget(
                id, input, currentUser.getUserId(), request.getRemoteAddr()
        ));
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasAnyAuthority('COMMITTEE_DECIDE', 'REQUEST_RECALL')")
    public ResponseEntity<ProcurementRequestResponse> reviewRequest(
            @PathVariable Long id,
            @Valid @RequestBody ReviewRequest input,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(workflowService.reviewRequest(
                id,
                input,
                currentUser.getUserId(),
                permissions(currentUser),
                request.getRemoteAddr()
        ));
    }

    private Set<String> permissions(CustomUserDetails currentUser) {
        return currentUser.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toUnmodifiableSet());
    }
}
