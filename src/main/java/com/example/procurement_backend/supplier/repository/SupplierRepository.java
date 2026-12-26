package com.example.procurement_backend.supplier.repository;

import com.example.procurement_backend.supplier.domain.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface SupplierRepository extends JpaRepository<Supplier, Long>, JpaSpecificationExecutor<Supplier> {

    boolean existsByBusinessRegNoIgnoreCase(String businessRegNo);

    Optional<Supplier> findByBusinessRegNoIgnoreCase(String businessRegNo);

    @Query("""
            SELECT DISTINCT s.category FROM Supplier s
            WHERE s.category IS NOT NULL AND TRIM(s.category) <> ''
            ORDER BY s.category ASC
            """)
    List<String> findDistinctCategories();
}
