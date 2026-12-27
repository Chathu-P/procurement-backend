package com.example.procurement_backend.workflow.repository;

import com.example.procurement_backend.workflow.domain.ProcurementRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProcurementRequestRepository
        extends JpaRepository<ProcurementRequest, Long>, JpaSpecificationExecutor<ProcurementRequest> {

    @Query(value = "SELECT pg_advisory_xact_lock(hashtext(:lockKey))", nativeQuery = true)
    Object lockReferenceGeneration(@Param("lockKey") String lockKey);

    @Query(value = """
            SELECT COALESCE(MAX(CAST(SUBSTRING(reference FROM 9) AS INTEGER)), 0)
            FROM procurement_requests
            WHERE reference LIKE CONCAT(:prefix, '%')
              AND reference ~ CONCAT('^', :prefix, '[0-9]+$')
            """, nativeQuery = true)
    int findMaximumReferenceNumber(@Param("prefix") String prefix);
}
