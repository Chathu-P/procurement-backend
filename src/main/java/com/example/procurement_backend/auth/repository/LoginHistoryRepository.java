package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.LoginHistory;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoginHistoryRepository extends JpaRepository<LoginHistory, Long> {
}
