package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.Permission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PermissionRepository extends JpaRepository<Permission, Long> {

    List<Permission> findByOrderByModuleAscCodeAsc();
}
