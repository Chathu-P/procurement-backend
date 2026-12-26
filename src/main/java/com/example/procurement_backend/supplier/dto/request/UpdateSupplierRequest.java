package com.example.procurement_backend.supplier.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public record UpdateSupplierRequest(
        @Size(max = 200, message = "Company name must not exceed 200 characters")
        String companyName,

        @Size(max = 60, message = "Business registration number must not exceed 60 characters")
        String businessRegNo,

        @Size(max = 100, message = "Category must not exceed 100 characters")
        String category,

        @Size(max = 150, message = "Contact person must not exceed 150 characters")
        String contactPerson,

        @Email(message = "Email must be a valid email address")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @Size(max = 30, message = "Phone must not exceed 30 characters")
        String phone,

        @Size(max = 1000, message = "Address must not exceed 1000 characters")
        String address
) {
}
