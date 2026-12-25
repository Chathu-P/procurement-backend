package com.example.procurement_backend.auth.api;

import com.example.procurement_backend.auth.dto.request.ActivateAccountRequest;
import com.example.procurement_backend.auth.dto.request.ChangePasswordRequest;
import com.example.procurement_backend.auth.dto.request.ForgotPasswordRequest;
import com.example.procurement_backend.auth.dto.request.LoginRequest;
import com.example.procurement_backend.auth.dto.request.RefreshTokenRequest;
import com.example.procurement_backend.auth.dto.request.ResetPasswordRequest;
import com.example.procurement_backend.auth.dto.response.AuthResponse;
import com.example.procurement_backend.auth.dto.response.UserResponse;
import com.example.procurement_backend.auth.security.CustomUserDetails;
import com.example.procurement_backend.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication", description = "Login, token refresh, account activation, and password lifecycle endpoints")
public class AuthController {

    private static final String REFRESH_COOKIE_NAME = "refreshToken";

    private final AuthService authService;
    private final long refreshExpirationDays;
    private final boolean cookieSecure;

    public AuthController(
            AuthService authService,
            @Value("${app.jwt.refresh-expiration-days}") long refreshExpirationDays,
            @Value("${app.auth.cookie-secure:false}") boolean cookieSecure
    ) {
        this.authService = authService;
        this.refreshExpirationDays = refreshExpirationDays;
        this.cookieSecure = cookieSecure;
    }

    @GetMapping("/health")
    @Operation(summary = "Check auth API availability")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "OK"));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate user and issue JWT + refresh cookie")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        AuthService.LoginResult result = authService.login(
                request, httpRequest.getRemoteAddr(), httpRequest.getHeader("User-Agent"));

        ResponseCookie cookie = buildRefreshCookie(result.rawRefreshToken(), Duration.ofDays(refreshExpirationDays));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(result.response());
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh token and issue a new access token")
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE_NAME, required = false) String cookieToken,
            @RequestBody(required = false) RefreshTokenRequest body,
            HttpServletRequest httpRequest
    ) {
        String rawToken = (cookieToken != null && !cookieToken.isBlank())
                ? cookieToken
                : (body != null ? body.refreshToken() : null);

        AuthService.LoginResult result = authService.refresh(
                rawToken, httpRequest.getRemoteAddr(), httpRequest.getHeader("User-Agent"));

        ResponseCookie cookie = buildRefreshCookie(result.rawRefreshToken(), Duration.ofDays(refreshExpirationDays));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(result.response());
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke refresh token and clear refresh cookie")
    public ResponseEntity<Map<String, String>> logout(
            @CookieValue(name = REFRESH_COOKIE_NAME, required = false) String cookieToken,
            @RequestBody(required = false) RefreshTokenRequest body
    ) {
        String rawToken = (cookieToken != null && !cookieToken.isBlank())
                ? cookieToken
                : (body != null ? body.refreshToken() : null);

        authService.logout(rawToken);

        ResponseCookie clearedCookie = buildRefreshCookie("", Duration.ZERO);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clearedCookie.toString())
                .body(Map.of("message", "Logged out"));
    }

    @PostMapping("/activate")
    @Operation(summary = "Activate account and set initial password using one-time invitation token")
    public ResponseEntity<Map<String, String>> activate(
            @Valid @RequestBody ActivateAccountRequest request,
            HttpServletRequest httpRequest
    ) {
        authService.activateAccount(request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(Map.of("message", "Account activated successfully"));
    }

    @PostMapping("/resend-invitation/{userId}")
    @PreAuthorize("hasAuthority('USER_RESET_CREDENTIALS')")
    @Operation(summary = "Revoke previous setup token and send a new invitation")
    public ResponseEntity<Map<String, String>> resendInvitation(
            @PathVariable Long userId,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest
    ) {
        Long actorId = currentUser == null ? null : currentUser.getUserId();
        authService.resendInvitation(userId, actorId, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(Map.of("message", "Invitation sent"));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password reset link")
    public ResponseEntity<Map<String, String>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        authService.forgotPassword(request);
        return ResponseEntity.ok(Map.of("message", "If the email is registered, a password reset link has been sent."));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password using a valid reset token")
    public ResponseEntity<Map<String, String>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        authService.resetPassword(request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(Map.of("message", "Password reset successfully"));
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change password for the currently authenticated user")
    public ResponseEntity<Map<String, String>> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest
    ) {
        authService.changePassword(currentUser.getUserId(), request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(Map.of("message", "Password changed successfully"));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current authenticated user details and permissions")
    public ResponseEntity<UserResponse> me(@AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(authService.getCurrentUser(currentUser.getUserId()));
    }

    private ResponseCookie buildRefreshCookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE_NAME, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/api/auth")
                .maxAge(maxAge)
                .build();
    }
}
