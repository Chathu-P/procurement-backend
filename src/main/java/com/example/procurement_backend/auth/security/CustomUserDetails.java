package com.example.procurement_backend.auth.security;

import com.example.procurement_backend.auth.domain.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public class CustomUserDetails implements UserDetails {

    private final Long userId;
    private final String email;
    private final String passwordHash;
    private final boolean activeAccount;
    private final boolean locked;
    private final Instant passwordChangedAt;
    private final List<SimpleGrantedAuthority> authorities;

    public CustomUserDetails(User user, List<String> permissionCodes) {
        this.userId = user.getId();
        this.email = user.getEmail();
        this.passwordHash = user.getPasswordHash();
        this.activeAccount = user.isActiveAccount();
        this.locked = user.isLocked();
        this.passwordChangedAt = user.getPasswordChangedAt();
        this.authorities = permissionCodes.stream()
                .map(SimpleGrantedAuthority::new)
                .toList();
    }

    public Long getUserId() {
        return userId;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return !locked;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return activeAccount;
    }
}
