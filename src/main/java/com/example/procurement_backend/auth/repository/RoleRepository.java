package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.Role;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {

    Optional<Role> findByCode(String code);

    //load role permission IDs
    @EntityGraph(attributePaths = "permissions")
    List<Role> findByActiveTrueOrderByNameAsc();
}
