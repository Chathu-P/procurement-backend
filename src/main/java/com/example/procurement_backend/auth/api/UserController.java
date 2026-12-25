package com.example.procurement_backend.auth.api;

import com.example.procurement_backend.auth.domain.User;
import com.example.procurement_backend.auth.dto.request.AssignPermissionsRequest;
import com.example.procurement_backend.auth.dto.request.CreateUserRequest;
import com.example.procurement_backend.auth.dto.request.UpdateUserRequest;
import com.example.procurement_backend.auth.dto.request.UpdateUserStatusRequest;
import com.example.procurement_backend.auth.dto.response.UserResponse;
import com.example.procurement_backend.auth.security.CustomUserDetails;
import com.example.procurement_backend.auth.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/api/users")
@Tag(name = "Users", description = "Admin user management endpoints")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('USER_CREATE')")
    @Operation(summary = "Create a new user (Admin)")
    public ResponseEntity<UserResponse> createUser(
            @Valid @RequestBody CreateUserRequest request,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest
    ) {
        Long actorId = currentUser == null ? null : currentUser.getUserId();
        UserResponse created = userService.createUser(request, actorId, httpRequest.getRemoteAddr());

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();

        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('USER_VIEW')")
    @Operation(summary = "List users (paginated with optional search and filters)")
    public ResponseEntity<Page<UserResponse>> listUsers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) User.Status status,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long roleId,
            @ParameterObject @PageableDefault(size = 20, sort = "id") Pageable pageable
    ) {
        return ResponseEntity.ok(userService.listUsers(search, status, departmentId, roleId, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_VIEW')")
    @Operation(summary = "Get a user by ID")
    public ResponseEntity<UserResponse> getUser(@PathVariable Long id) {
        return ResponseEntity.ok(userService.getUser(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    @Operation(summary = "Update user details")
    public ResponseEntity<UserResponse> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserRequest request,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest
    ) {
        Long actorId = currentUser == null ? null : currentUser.getUserId();
        return ResponseEntity.ok(userService.updateUser(id, request, actorId, httpRequest.getRemoteAddr()));
    }

    @PutMapping("/{id}/permissions")
    @PreAuthorize("hasAuthority('PERMISSION_ASSIGN')")
    @Operation(summary = "Update a user's assigned permissions")
    public ResponseEntity<UserResponse> updatePermissions(
            @PathVariable Long id,
            @Valid @RequestBody AssignPermissionsRequest request,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest
    ) {
        Long actorId = currentUser == null ? null : currentUser.getUserId();
        return ResponseEntity.ok(userService.updatePermissions(id, request, actorId, httpRequest.getRemoteAddr()));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('USER_SUSPEND')")
    @Operation(summary = "Suspend, deactivate, or reactivate a user")
    public ResponseEntity<UserResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserStatusRequest request,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest
    ) {
        Long actorId = currentUser == null ? null : currentUser.getUserId();
        return ResponseEntity.ok(userService.updateStatus(id, request, actorId, httpRequest.getRemoteAddr()));
    }
}
