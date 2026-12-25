package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.Department;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    //Find all active departments, sorted alphabetically by name
    List<Department> findByActiveTrueOrderByNameAsc();
}
