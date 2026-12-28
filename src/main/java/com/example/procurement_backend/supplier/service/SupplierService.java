package com.example.procurement_backend.supplier.service;

import com.example.procurement_backend.auth.repository.UserRepository;
import com.example.procurement_backend.supplier.domain.Supplier;
import com.example.procurement_backend.supplier.dto.request.CreateSupplierRequest;
import com.example.procurement_backend.supplier.dto.request.UpdateSupplierRequest;
import com.example.procurement_backend.supplier.dto.response.SupplierResponse;
import com.example.procurement_backend.supplier.repository.SupplierRepository;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final UserRepository userRepository;

    public SupplierService(SupplierRepository supplierRepository, UserRepository userRepository) {
        this.supplierRepository = supplierRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Page<SupplierResponse> listSuppliers(
            String search,
            String category,
            Boolean active,
            Pageable pageable
    ) {
        String cleanSearch = (search == null || search.isBlank()) ? null : search.trim().toLowerCase();
        String cleanCategory = (category == null || category.isBlank()) ? null : category.trim().toLowerCase();

        Specification<Supplier> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            if (cleanCategory != null) {
                predicates.add(cb.equal(cb.lower(root.get("category")), cleanCategory));
            }
            if (cleanSearch != null) {
                String pattern = "%" + cleanSearch + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("companyName")), pattern),
                        cb.like(cb.lower(root.get("businessRegNo")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("contactPerson"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("email"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("address"), "")), pattern),
                        cb.like(cb.lower(root.get("category")), pattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Pageable effectivePageable = pageable.getSort().isSorted()
                ? pageable
                : PageRequest.of(
                        pageable.getPageNumber(),
                        pageable.getPageSize(),
                        Sort.by(
                                Sort.Order.desc("active"),
                                Sort.Order.desc("createdAt"),
                                Sort.Order.desc("id")
                        )
                );

        return supplierRepository.findAll(spec, effectivePageable)
                .map(SupplierResponse::from);
    }

    @Transactional(readOnly = true)
    public List<String> listCategories() {
        return supplierRepository.findDistinctCategories();
    }

    @Transactional(readOnly = true)
    public SupplierResponse getSupplier(Long id) {
        Supplier supplier = supplierRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Supplier not found: " + id));
        return SupplierResponse.from(supplier);
    }

    @Transactional
    public SupplierResponse createSupplier(CreateSupplierRequest request, Long actorUserId) {
        String regNo = request.businessRegNo().trim();
        if (supplierRepository.existsByBusinessRegNoIgnoreCase(regNo)) {
            throw new DataIntegrityViolationException("A supplier with this business registration number already exists.");
        }

        Supplier supplier = new Supplier(
                request.companyName().trim(),
                regNo,
                request.category().trim(),
                trimOrNull(request.contactPerson()),
                trimOrNull(request.email()),
                trimOrNull(request.phone()),
                trimOrNull(request.address())
        );

        if (actorUserId != null) {
            supplier.setCreatedBy(userRepository.getReferenceById(actorUserId));
        }

        Supplier saved = supplierRepository.saveAndFlush(supplier);
        return SupplierResponse.from(saved);
    }

    @Transactional
    public SupplierResponse updateSupplier(Long id, UpdateSupplierRequest request) {
        Supplier supplier = supplierRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Supplier not found: " + id));

        if (request.companyName() != null) {
            if (request.companyName().isBlank()) {
                throw new IllegalArgumentException("Company name cannot be blank");
            }
            supplier.setCompanyName(request.companyName().trim());
        }

        if (request.businessRegNo() != null) {
            String regNo = request.businessRegNo().trim();
            if (regNo.isBlank()) {
                throw new IllegalArgumentException("Business registration number cannot be blank");
            }
            supplierRepository.findByBusinessRegNoIgnoreCase(regNo)
                    .filter(existing -> !existing.getId().equals(id))
                    .ifPresent(existing -> {
                        throw new DataIntegrityViolationException(
                                "A supplier with this business registration number already exists.");
                    });
            supplier.setBusinessRegNo(regNo);
        }

        if (request.category() != null) {
            if (request.category().isBlank()) {
                throw new IllegalArgumentException("Category cannot be blank");
            }
            supplier.setCategory(request.category().trim());
        }

        if (request.contactPerson() != null) {
            supplier.setContactPerson(trimOrNull(request.contactPerson()));
        }
        if (request.email() != null) {
            supplier.setEmail(trimOrNull(request.email()));
        }
        if (request.phone() != null) {
            supplier.setPhone(trimOrNull(request.phone()));
        }
        if (request.address() != null) {
            supplier.setAddress(trimOrNull(request.address()));
        }

        Supplier saved = supplierRepository.saveAndFlush(supplier);
        return SupplierResponse.from(saved);
    }

    @Transactional
    public SupplierResponse updateStatus(Long id, boolean active) {
        Supplier supplier = supplierRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Supplier not found: " + id));
        supplier.setActive(active);
        Supplier saved = supplierRepository.saveAndFlush(supplier);
        return SupplierResponse.from(saved);
    }

    @Transactional
    public void deactivateSupplier(Long id) {
        Supplier supplier = supplierRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Supplier not found: " + id));
        supplier.setActive(false);
        supplierRepository.save(supplier);
    }

    private String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
