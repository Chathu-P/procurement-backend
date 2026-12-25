package com.example.procurement_backend.auth.service;

import com.example.procurement_backend.auth.dto.response.DepartmentResponse;
import com.example.procurement_backend.auth.dto.response.PermissionResponse;
import com.example.procurement_backend.auth.dto.response.RoleResponse;
import com.example.procurement_backend.auth.repository.DepartmentRepository;
import com.example.procurement_backend.auth.repository.PermissionRepository;
import com.example.procurement_backend.auth.repository.RoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ReferenceDataService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final DepartmentRepository departmentRepository;

    public ReferenceDataService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            DepartmentRepository departmentRepository
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.departmentRepository = departmentRepository;
    }

    @Transactional(readOnly = true)
    public List<RoleResponse> getActiveRoles() {
        return roleRepository.findByActiveTrueOrderByNameAsc().stream()
                .map(RoleResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionResponse> getAllPermissions() {
        return permissionRepository.findByOrderByModuleAscCodeAsc().stream()
                .map(PermissionResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DepartmentResponse> getActiveDepartments() {
        return departmentRepository.findByActiveTrueOrderByNameAsc().stream()
                .map(DepartmentResponse::from)
                .toList();
    }
}
