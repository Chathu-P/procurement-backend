package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.Department;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    //Find all active departments, sorted alphabetically by name
    List<Department> findByActiveTrueOrderByNameAsc();

    Optional<Department> findByNameIgnoreCaseAndActiveTrue(String name);
}
