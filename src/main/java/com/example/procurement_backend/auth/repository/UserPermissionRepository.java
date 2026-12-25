package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.UserPermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface UserPermissionRepository extends JpaRepository<UserPermission, Long> {

    List<UserPermission> findByUserId(Long userId);

    void deleteByUserId(Long userId);

    @Query("SELECT up.permission.code FROM UserPermission up WHERE up.user.id = :userId ORDER BY up.permission.code")
    List<String> findPermissionCodesByUserId(Long userId);
}
