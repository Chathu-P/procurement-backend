package com.example.procurement_backend.auth.repository;

import com.example.procurement_backend.auth.domain.UserToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface UserTokenRepository extends JpaRepository<UserToken, Long> {

    Optional<UserToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("UPDATE UserToken t SET t.revokedAt = :now WHERE t.user.id = :userId AND t.tokenType = :type AND t.usedAt IS NULL AND t.revokedAt IS NULL")
    void revokeActiveTokens(Long userId, UserToken.TokenType type, Instant now);
}
