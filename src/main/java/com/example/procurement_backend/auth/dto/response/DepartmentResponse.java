package com.example.procurement_backend.auth.dto.response;

import com.example.procurement_backend.auth.domain.Department;

public record DepartmentResponse(
        Long id,
        String code,
        String name,
        String faculty
) {
    public static DepartmentResponse from(Department department) {
        return new DepartmentResponse(
                department.getId(),
                department.getCode(),
                department.getName(),
                department.getFaculty()
        );
    }
}
