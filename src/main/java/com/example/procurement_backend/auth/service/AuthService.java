package com.example.procurement_backend.auth.service;

import com.example.procurement_backend.auth.domain.LoginHistory;
import com.example.procurement_backend.auth.domain.RefreshToken;
import com.example.procurement_backend.auth.domain.User;
import com.example.procurement_backend.auth.domain.UserToken;
import com.example.procurement_backend.auth.dto.request.ActivateAccountRequest;
import com.example.procurement_backend.auth.dto.request.ChangePasswordRequest;
import com.example.procurement_backend.auth.dto.request.ForgotPasswordRequest;
import com.example.procurement_backend.auth.dto.request.LoginRequest;
import com.example.procurement_backend.auth.dto.request.ResetPasswordRequest;
import com.example.procurement_backend.auth.dto.response.AuthResponse;
import com.example.procurement_backend.auth.dto.response.UserResponse;
import com.example.procurement_backend.auth.repository.LoginHistoryRepository;
import com.example.procurement_backend.auth.repository.RefreshTokenRepository;
import com.example.procurement_backend.auth.repository.UserPermissionRepository;
import com.example.procurement_backend.auth.repository.UserRepository;
import com.example.procurement_backend.auth.repository.UserTokenRepository;
import com.example.procurement_backend.auth.security.JwtService;
import com.example.procurement_backend.auth.security.TokenHashUtil;
import com.example.procurement_backend.common.audit.AuditContext;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 3;
    private static final long LOCK_MINUTES = 180;

    public record LoginResult(AuthResponse response, String rawRefreshToken) {}

    private final UserRepository userRepository;
    private final UserPermissionRepository userPermissionRepository;
    private final UserTokenRepository userTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginHistoryRepository loginHistoryRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditContext auditContext;
    private final ApplicationEventPublisher eventPublisher;
    private final long refreshExpirationDays;
    private final long invitationHours;
    private final long resetHours;

    public AuthService(
            UserRepository userRepository,
            UserPermissionRepository userPermissionRepository,
            UserTokenRepository userTokenRepository,
            RefreshTokenRepository refreshTokenRepository,
            LoginHistoryRepository loginHistoryRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            AuditContext auditContext,
            ApplicationEventPublisher eventPublisher,
            @Value("${app.jwt.refresh-expiration-days}") long refreshExpirationDays,
            @Value("${app.auth.invitation-expiration-hours}") long invitationHours,
            @Value("${app.auth.reset-expiration-hours}") long resetHours
    ) {
        this.userRepository = userRepository;
        this.userPermissionRepository = userPermissionRepository;
        this.userTokenRepository = userTokenRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.loginHistoryRepository = loginHistoryRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditContext = auditContext;
        this.eventPublisher = eventPublisher;
        this.refreshExpirationDays = refreshExpirationDays;
        this.invitationHours = invitationHours;
        this.resetHours = resetHours;
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public LoginResult login(LoginRequest request, String ipAddress, String userAgent) {
        String email = request.email().trim().toLowerCase();
        String trimmedUa = trimUserAgent(userAgent);

        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            loginHistoryRepository.save(new LoginHistory(null, email, false, "USER_NOT_FOUND", ipAddress, trimmedUa));
            throw new BadCredentialsException("Invalid email or password");
        }

        if (user.isSetupPending()) {
            loginHistoryRepository.save(new LoginHistory(user, email, false, "SETUP_PENDING", ipAddress, trimmedUa));
            throw new BadCredentialsException("Account activation is not completed");
        }

        if (!user.isActiveAccount()) {
            loginHistoryRepository.save(new LoginHistory(user, email, false, "ACCOUNT_" + user.getStatus().name(), ipAddress, trimmedUa));
            throw new BadCredentialsException("Account is not active");
        }

        if (user.isLocked()) {
            loginHistoryRepository.save(new LoginHistory(user, email, false, "ACCOUNT_LOCKED", ipAddress, trimmedUa));
            throw new BadCredentialsException("Account is temporarily locked. Try again later.");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            int attempts = user.getFailedLoginCount() + 1;
            user.setFailedLoginCount(attempts);
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                user.setLockedUntil(Instant.now().plus(LOCK_MINUTES, ChronoUnit.MINUTES));
            }
            userRepository.save(user);
            loginHistoryRepository.save(new LoginHistory(user, email, false, "INVALID_PASSWORD", ipAddress, trimmedUa));
            throw new BadCredentialsException("Invalid email or password");
        }

        Instant now = Instant.now();
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        userRepository.save(user);
        loginHistoryRepository.save(new LoginHistory(user, email, true, null, ipAddress, trimmedUa));

        return issueTokens(user, ipAddress, trimmedUa);
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public LoginResult refresh(String rawRefreshToken, String ipAddress, String userAgent) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BadCredentialsException("Refresh token is missing");
        }

        String hash = TokenHashUtil.sha256Hex(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new BadCredentialsException("Invalid refresh token"));

        Instant now = Instant.now();
        User user = existing.getUser();

        if (existing.getRevokedAt() != null) {
            // Reuse detected: revoke all active refresh tokens for this user
            refreshTokenRepository.revokeAllForUser(user.getId(), now);
            throw new BadCredentialsException("Refresh token was already used or revoked");
        }

        if (!existing.isActive() || !user.isActiveAccount() || user.isLocked()) {
            throw new BadCredentialsException("Refresh token is expired or account is inactive");
        }

        existing.setRevokedAt(now);
        refreshTokenRepository.save(existing);

        return issueTokens(user, ipAddress, trimUserAgent(userAgent));
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String hash = TokenHashUtil.sha256Hex(rawRefreshToken);
        refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
            if (token.getRevokedAt() == null) {
                token.setRevokedAt(Instant.now());
                refreshTokenRepository.save(token);
            }
        });
    }

    @Transactional
    public void activateAccount(ActivateAccountRequest request, String ipAddress) {
        String hash = TokenHashUtil.sha256Hex(request.token().trim());
        UserToken token = userTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new IllegalArgumentException("Invalid activation token"));

        if (token.getTokenType() != UserToken.TokenType.ACCOUNT_SETUP || !token.isUsable()) {
            throw new IllegalArgumentException("Activation token is expired, used, or revoked");
        }

        User user = token.getUser();
        if (user.getStatus() == User.Status.SUSPENDED
                || user.getStatus() == User.Status.DEACTIVATED
                || user.getStatus() == User.Status.REJECTED) {
            throw new IllegalArgumentException("Account is not eligible for activation");
        }

        auditContext.setActor(user.getId(), ipAddress);

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setMustChangePassword(false);
        user.setPasswordChangedAt(now);
        user.setStatus(User.Status.VERIFIED);
        userRepository.save(user);

        token.setUsedAt(now);
        userTokenRepository.save(token);
    }

    @Transactional
    public void resendInvitation(Long userId, Long actorUserId, String ipAddress) {
        auditContext.setActor(actorUserId, ipAddress);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("User not found: " + userId));

        if (!user.isSetupPending()) {
            throw new IllegalArgumentException("User has already completed account setup");
        }

        Instant now = Instant.now();
        userTokenRepository.revokeActiveTokens(userId, UserToken.TokenType.ACCOUNT_SETUP, now);

        String rawToken = TokenHashUtil.generateRawToken();
        UserToken setupToken = new UserToken();
        setupToken.setUser(user);
        setupToken.setTokenType(UserToken.TokenType.ACCOUNT_SETUP);
        setupToken.setTokenHash(TokenHashUtil.sha256Hex(rawToken));
        setupToken.setExpiresAt(now.plus(Duration.ofHours(invitationHours)));
        setupToken.setCreatedBy(actorUserId == null ? null : userRepository.getReferenceById(actorUserId));
        userTokenRepository.save(setupToken);

        eventPublisher.publishEvent(new AuthNotificationEvent.AccountSetup(user.getEmail(), rawToken));
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        String email = request.email().trim().toLowerCase();
        userRepository.findByEmailIgnoreCase(email).ifPresent(user -> {
            if (!user.isActiveAccount() || user.isSetupPending()) {
                return;
            }
            Instant now = Instant.now();
            userTokenRepository.revokeActiveTokens(user.getId(), UserToken.TokenType.PASSWORD_RESET, now);

            String rawToken = TokenHashUtil.generateRawToken();
            UserToken resetToken = new UserToken();
            resetToken.setUser(user);
            resetToken.setTokenType(UserToken.TokenType.PASSWORD_RESET);
            resetToken.setTokenHash(TokenHashUtil.sha256Hex(rawToken));
            resetToken.setExpiresAt(now.plus(Duration.ofHours(resetHours)));
            userTokenRepository.save(resetToken);

            eventPublisher.publishEvent(new AuthNotificationEvent.PasswordReset(user.getEmail(), rawToken));
        });
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request, String ipAddress) {
        String hash = TokenHashUtil.sha256Hex(request.token().trim());
        UserToken token = userTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new IllegalArgumentException("Invalid password reset token"));

        if (token.getTokenType() != UserToken.TokenType.PASSWORD_RESET || !token.isUsable()) {
            throw new IllegalArgumentException("Password reset token is expired, used, or revoked");
        }

        User user = token.getUser();
        if (!user.isActiveAccount()) {
            throw new IllegalArgumentException("Account is not active");
        }

        auditContext.setActor(user.getId(), ipAddress);

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        user.setPasswordChangedAt(now);
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        userRepository.save(user);

        token.setUsedAt(now);
        userTokenRepository.save(token);

        refreshTokenRepository.revokeAllForUser(user.getId(), now);
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request, String ipAddress) {
        auditContext.setActor(userId, ipAddress);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("User not found: " + userId));

        if (user.getPasswordHash() == null || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadCredentialsException("Current password is incorrect");
        }

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        user.setPasswordChangedAt(now);
        userRepository.save(user);

        refreshTokenRepository.revokeAllForUser(userId, now);
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("User not found: " + userId));
        List<String> permissions = userPermissionRepository.findPermissionCodesByUserId(userId);
        return UserResponse.from(user, permissions);
    }

    private LoginResult issueTokens(User user, String ipAddress, String userAgent) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getEmail());

        String rawRefreshToken = TokenHashUtil.generateRawToken();
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(user);
        refreshToken.setTokenHash(TokenHashUtil.sha256Hex(rawRefreshToken));
        refreshToken.setExpiresAt(Instant.now().plus(refreshExpirationDays, ChronoUnit.DAYS));
        refreshToken.setIpAddress(ipAddress);
        refreshToken.setUserAgent(userAgent);
        refreshTokenRepository.save(refreshToken);

        List<String> permissions = userPermissionRepository.findPermissionCodesByUserId(user.getId());
        AuthResponse response = new AuthResponse(accessToken, "Bearer", UserResponse.from(user, permissions));
        return new LoginResult(response, rawRefreshToken);
    }

    private String trimUserAgent(String userAgent) {
        if (userAgent == null) return null;
        return userAgent.length() > 300 ? userAgent.substring(0, 300) : userAgent;
    }
}
