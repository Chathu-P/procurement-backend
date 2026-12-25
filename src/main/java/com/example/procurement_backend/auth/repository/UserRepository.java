package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    //Check whether an email already exists, ignoring uppercase/lowercase differences.
    boolean existsByEmailIgnoreCase(String email);

    //Check whether an employee number already exists.
    boolean existsByEmployeeNo(String employeeNo);

    //Find a user by email, ignoring uppercase/lowercase differences.
    Optional<User> findByEmailIgnoreCase(String email);
}
