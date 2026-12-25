package com.example.procurement_backend.auth.api;

import com.example.procurement_backend.auth.dto.response.PermissionResponse;
import com.example.procurement_backend.auth.dto.response.RoleResponse;
import com.example.procurement_backend.auth.service.ReferenceDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@Tag(name = "Roles & Permissions", description = "Role templates and available permissions for user management")
public class RoleController {

    private final ReferenceDataService referenceDataService;

    public RoleController(ReferenceDataService referenceDataService) {
        this.referenceDataService = referenceDataService;
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('ROLE_VIEW')")
    @Operation(summary = "List active role templates with their default permission IDs")
    public ResponseEntity<List<RoleResponse>> getActiveRoles() {
        return ResponseEntity.ok(referenceDataService.getActiveRoles());
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('ROLE_VIEW')")
    @Operation(summary = "List all available permissions ordered by module and code")
    public ResponseEntity<List<PermissionResponse>> getAllPermissions() {
        return ResponseEntity.ok(referenceDataService.getAllPermissions());
    }
}
