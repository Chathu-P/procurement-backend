package com.example.procurement_backend.auth.service;

import com.example.procurement_backend.auth.domain.Department;
import com.example.procurement_backend.auth.domain.Permission;
import com.example.procurement_backend.auth.domain.Role;
import com.example.procurement_backend.auth.domain.User;
import com.example.procurement_backend.auth.domain.UserPermission;
import com.example.procurement_backend.auth.domain.UserToken;
import com.example.procurement_backend.auth.dto.request.AssignPermissionsRequest;
import com.example.procurement_backend.auth.dto.request.CreateUserRequest;
import com.example.procurement_backend.auth.dto.request.UpdateUserRequest;
import com.example.procurement_backend.auth.dto.request.UpdateUserStatusRequest;
import com.example.procurement_backend.auth.dto.response.UserResponse;
import com.example.procurement_backend.auth.repository.DepartmentRepository;
import com.example.procurement_backend.auth.repository.PermissionRepository;
import com.example.procurement_backend.auth.repository.RoleRepository;
import com.example.procurement_backend.auth.repository.UserPermissionRepository;
import com.example.procurement_backend.auth.repository.UserRepository;
import com.example.procurement_backend.auth.repository.UserTokenRepository;
import com.example.procurement_backend.auth.security.TokenHashUtil;
import com.example.procurement_backend.common.audit.AuditContext;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserPermissionRepository userPermissionRepository;
    private final UserTokenRepository userTokenRepository;
    private final AuditContext auditContext;
    private final ApplicationEventPublisher eventPublisher;
    private final long invitationHours;

    public UserService(
            UserRepository userRepository,
            DepartmentRepository departmentRepository,
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            UserPermissionRepository userPermissionRepository,
            UserTokenRepository userTokenRepository,
            AuditContext auditContext,
            ApplicationEventPublisher eventPublisher,
            @Value("${app.auth.invitation-expiration-hours}") long invitationHours
    ) {
        this.userRepository = userRepository;
        this.departmentRepository = departmentRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.userPermissionRepository = userPermissionRepository;
        this.userTokenRepository = userTokenRepository;
        this.auditContext = auditContext;
        this.eventPublisher = eventPublisher;
        this.invitationHours = invitationHours;
    }

    @Transactional
    public UserResponse createUser(CreateUserRequest request, Long actorUserId, String clientIp) {
        auditContext.setActor(actorUserId, clientIp);

        String normalizedEmail = request.email().trim().toLowerCase();
        String normalizedEmployeeNo = request.employeeNo().trim();

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalArgumentException("Email is already registered: " + normalizedEmail);
        }
        if (userRepository.existsByEmployeeNo(normalizedEmployeeNo)) {
            throw new IllegalArgumentException("Employee number is already registered: " + normalizedEmployeeNo);
        }

        Department department = findDepartmentIfPresent(request.departmentId());
        Role role = findRoleIfPresent(request.roleId());
        User verifiedBy = actorUserId == null ? null : userRepository.getReferenceById(actorUserId);

        User user = new User(normalizedEmail, request.fullName().trim(), normalizedEmployeeNo);
        user.setDesignation(trimToNull(request.designation()));
        user.setPhone(trimToNull(request.phone()));
        user.setDepartment(department);
        user.setRole(role);
        user.setStatus(User.Status.PENDING_VERIFICATION);
        user.setMustChangePassword(true);
        user.setVerifiedBy(verifiedBy);
        user.setVerifiedAt(Instant.now());

        User savedUser = userRepository.save(user);

        Collection<Permission> permissionsToAssign = resolvePermissions(request.permissionIds(), role);
        if (!permissionsToAssign.isEmpty()) {
            List<UserPermission> userPermissions = permissionsToAssign.stream()
                    .map(permission -> new UserPermission(savedUser, permission, verifiedBy))
                    .toList();
            userPermissionRepository.saveAll(userPermissions);
        }

        String rawToken = TokenHashUtil.generateRawToken();
        UserToken setupToken = new UserToken();
        setupToken.setUser(savedUser);
        setupToken.setTokenType(UserToken.TokenType.ACCOUNT_SETUP);
        setupToken.setTokenHash(TokenHashUtil.sha256Hex(rawToken));
        setupToken.setExpiresAt(Instant.now().plus(Duration.ofHours(invitationHours)));
        setupToken.setCreatedBy(verifiedBy);
        userTokenRepository.save(setupToken);

        eventPublisher.publishEvent(new AuthNotificationEvent.AccountSetup(savedUser.getEmail(), rawToken));

        List<String> permissionCodes = permissionsToAssign.stream()
                .map(Permission::getCode)
                .sorted()
                .toList();

        return UserResponse.from(savedUser, permissionCodes);
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listUsers(
            String search,
            User.Status status,
            Long departmentId,
            Long roleId,
            Pageable pageable
    ) {
        Specification<User> spec = buildFilterSpec(search, status, departmentId, roleId);
        return userRepository.findAll(spec, pageable)
                .map(user -> UserResponse.from(user, userPermissionRepository.findPermissionCodesByUserId(user.getId())));
    }

    private Specification<User> buildFilterSpec(
            String search,
            User.Status status,
            Long departmentId,
            Long roleId
    ) {
        Specification<User> spec = (root, query, cb) -> cb.conjunction();

        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("fullName")), pattern),
                    cb.like(cb.lower(root.get("email")), pattern),
                    cb.like(cb.lower(root.get("employeeNo")), pattern)
            ));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (departmentId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("department").get("id"), departmentId));
        }
        if (roleId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("role").get("id"), roleId));
        }
        return spec;
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(Long userId) {
        User user = findUserOrThrow(userId);
        List<String> permissionCodes = userPermissionRepository.findPermissionCodesByUserId(userId);
        return UserResponse.from(user, permissionCodes);
    }

    @Transactional
    public UserResponse updateUser(Long userId, UpdateUserRequest request, Long actorUserId, String clientIp) {
        auditContext.setActor(actorUserId, clientIp);

        User user = findUserOrThrow(userId);
        user.setFullName(request.fullName().trim());
        user.setDesignation(trimToNull(request.designation()));
        user.setPhone(trimToNull(request.phone()));
        user.setDepartment(findDepartmentIfPresent(request.departmentId()));
        user.setRole(findRoleIfPresent(request.roleId()));

        User saved = userRepository.save(user);
        List<String> permissionCodes = userPermissionRepository.findPermissionCodesByUserId(userId);
        return UserResponse.from(saved, permissionCodes);
    }

    @Transactional
    public UserResponse updateStatus(Long userId, UpdateUserStatusRequest request, Long actorUserId, String clientIp) {
        if (actorUserId != null && actorUserId.equals(userId)
                && (request.status() == User.Status.SUSPENDED || request.status() == User.Status.DEACTIVATED)) {
            throw new AccessDeniedException("You cannot suspend or deactivate your own account");
        }

        auditContext.setActor(actorUserId, clientIp);

        User user = findUserOrThrow(userId);
        user.setStatus(request.status());
        user.setStatusReason(trimToNull(request.statusReason()));

        User saved = userRepository.save(user);
        List<String> permissionCodes = userPermissionRepository.findPermissionCodesByUserId(userId);
        return UserResponse.from(saved, permissionCodes);
    }

    @Transactional
    public UserResponse updatePermissions(Long userId, AssignPermissionsRequest request, Long actorUserId, String clientIp) {
        if (actorUserId != null && actorUserId.equals(userId)) {
            throw new AccessDeniedException("You cannot modify your own permissions");
        }

        auditContext.setActor(actorUserId, clientIp);

        User user = findUserOrThrow(userId);
        User grantedBy = actorUserId == null ? null : userRepository.getReferenceById(actorUserId);

        List<Permission> permissions = request.permissionIds().isEmpty()
                ? List.of()
                : permissionRepository.findAllById(request.permissionIds());

        if (permissions.size() != request.permissionIds().size()) {
            throw new EntityNotFoundException("One or more permission IDs do not exist");
        }

        userPermissionRepository.deleteByUserId(userId);
        userPermissionRepository.flush();

        if (!permissions.isEmpty()) {
            List<UserPermission> rows = permissions.stream()
                    .map(permission -> new UserPermission(user, permission, grantedBy))
                    .toList();
            userPermissionRepository.saveAll(rows);
        }

        List<String> permissionCodes = permissions.stream()
                .map(Permission::getCode)
                .sorted()
                .toList();

        return UserResponse.from(user, permissionCodes);
    }

    private User findUserOrThrow(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("User not found: " + userId));
    }

    private Department findDepartmentIfPresent(Long departmentId) {
        if (departmentId == null) return null;
        return departmentRepository.findById(departmentId)
                .orElseThrow(() -> new EntityNotFoundException("Department not found: " + departmentId));
    }

    private Role findRoleIfPresent(Long roleId) {
        if (roleId == null) return null;
        return roleRepository.findById(roleId)
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + roleId));
    }

    private Collection<Permission> resolvePermissions(Set<Long> permissionIds, Role role) {
        if (permissionIds != null && !permissionIds.isEmpty()) {
            List<Permission> found = permissionRepository.findAllById(permissionIds);
            if (found.size() != permissionIds.size()) {
                throw new EntityNotFoundException("One or more permission IDs do not exist");
            }
            return found;
        }
        if (role != null) {
            return role.getPermissions();
        }
        return List.of();
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
