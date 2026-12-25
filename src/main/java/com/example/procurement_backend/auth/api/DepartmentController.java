package com.example.procurement_backend.auth.api;

import com.example.procurement_backend.auth.dto.response.DepartmentResponse;
import com.example.procurement_backend.auth.service.ReferenceDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/departments")
@Tag(name = "Departments", description = "University departments reference endpoints")
public class DepartmentController {

    private final ReferenceDataService referenceDataService;

    public DepartmentController(ReferenceDataService referenceDataService) {
        this.referenceDataService = referenceDataService;
    }

    @GetMapping
    @Operation(summary = "List active departments")
    public ResponseEntity<List<DepartmentResponse>> getActiveDepartments() {
        return ResponseEntity.ok(referenceDataService.getActiveDepartments());
    }
}
