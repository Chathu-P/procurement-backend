package com.example.procurement_backend.supplier.api;

import com.example.procurement_backend.auth.security.CustomUserDetails;
import com.example.procurement_backend.supplier.dto.request.CreateSupplierRequest;
import com.example.procurement_backend.supplier.dto.request.UpdateSupplierRequest;
import com.example.procurement_backend.supplier.dto.request.UpdateSupplierStatusRequest;
import com.example.procurement_backend.supplier.dto.response.SupplierResponse;
import com.example.procurement_backend.supplier.service.SupplierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/suppliers")
@Tag(name = "Suppliers", description = "Supplier master record management endpoints")
public class SupplierController {

    private final SupplierService supplierService;

    public SupplierController(SupplierService supplierService) {
        this.supplierService = supplierService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SUPPLIER_VIEW')")
    @Operation(summary = "List suppliers (paginated with optional search, category, and active status filter)")
    public ResponseEntity<Page<SupplierResponse>> listSuppliers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(size = 12) Pageable pageable
    ) {
        return ResponseEntity.ok(supplierService.listSuppliers(search, category, active, pageable));
    }

    @GetMapping("/categories")
    @PreAuthorize("hasAuthority('SUPPLIER_VIEW')")
    @Operation(summary = "List distinct supplier categories")
    public ResponseEntity<List<String>> listCategories() {
        return ResponseEntity.ok(supplierService.listCategories());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('SUPPLIER_VIEW')")
    @Operation(summary = "Get a supplier by ID")
    public ResponseEntity<SupplierResponse> getSupplier(@PathVariable Long id) {
        return ResponseEntity.ok(supplierService.getSupplier(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    @Operation(summary = "Register a new supplier")
    public ResponseEntity<SupplierResponse> createSupplier(
            @Valid @RequestBody CreateSupplierRequest request,
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        Long actorId = currentUser == null ? null : currentUser.getUserId();
        SupplierResponse created = supplierService.createSupplier(request, actorId);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();

        return ResponseEntity.created(location).body(created);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    @Operation(summary = "Update an existing supplier")
    public ResponseEntity<SupplierResponse> updateSupplier(
            @PathVariable Long id,
            @Valid @RequestBody UpdateSupplierRequest request
    ) {
        return ResponseEntity.ok(supplierService.updateSupplier(id, request));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    @Operation(summary = "Activate or deactivate a supplier")
    public ResponseEntity<SupplierResponse> updateSupplierStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateSupplierStatusRequest request
    ) {
        return ResponseEntity.ok(supplierService.updateStatus(id, request.active()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    @Operation(summary = "Deactivate a supplier (soft delete)")
    public ResponseEntity<Void> deactivateSupplier(@PathVariable Long id) {
        supplierService.deactivateSupplier(id);
        return ResponseEntity.noContent().build();
    }
}
