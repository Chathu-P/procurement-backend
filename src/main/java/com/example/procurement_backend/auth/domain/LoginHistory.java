package com.example.procurement_backend.auth.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "login_history")
public class LoginHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "email_attempted", nullable = false, length = 255)
    private String emailAttempted;

    @Column(name = "success", nullable = false)
    private boolean success;

    @Column(name = "failure_reason", length = 50)
    private String failureReason;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    @Column(name = "attempted_at", nullable = false, insertable = false, updatable = false)
    private Instant attemptedAt;

    public LoginHistory() {
    }

    public LoginHistory(User user, String emailAttempted, boolean success,
                        String failureReason, String ipAddress, String userAgent) {
        this.user = user;
        this.emailAttempted = emailAttempted;
        this.success = success;
        this.failureReason = failureReason;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
    }

    public Long getId() { return id; }
}
