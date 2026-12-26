package com.example.procurement_backend.supplier.dto.response;

import com.example.procurement_backend.supplier.domain.Supplier;

import java.time.Instant;

public record SupplierResponse(
        Long id,
        String companyName,
        String businessRegNo,
        String category,
        String contactPerson,
        String email,
        String phone,
        String address,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        Long version
) {
    public static SupplierResponse from(Supplier supplier) {
        return new SupplierResponse(
                supplier.getId(),
                supplier.getCompanyName(),
                supplier.getBusinessRegNo(),
                supplier.getCategory(),
                supplier.getContactPerson() == null ? "" : supplier.getContactPerson(),
                supplier.getEmail() == null ? "" : supplier.getEmail(),
                supplier.getPhone() == null ? "" : supplier.getPhone(),
                supplier.getAddress() == null ? "" : supplier.getAddress(),
                supplier.isActive(),
                supplier.getCreatedAt(),
                supplier.getUpdatedAt(),
                supplier.getVersion()
        );
    }
}
