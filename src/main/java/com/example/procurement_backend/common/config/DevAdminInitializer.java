package com.example.procurement_backend.common.config;

import com.example.procurement_backend.auth.domain.User;
import com.example.procurement_backend.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
@Profile("dev")
public class DevAdminInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminInitialPassword;

    public DevAdminInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${ADMIN_INITIAL_PASSWORD:}") String adminInitialPassword
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminInitialPassword = adminInitialPassword;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (adminInitialPassword.isBlank()) {
            return;
        }

        userRepository.findByEmailIgnoreCase("admin@uwu.ac.lk").ifPresent(admin -> {
            if (admin.getPasswordHash() == null) {
                admin.setPasswordHash(passwordEncoder.encode(adminInitialPassword));
                admin.setStatus(User.Status.VERIFIED);
                admin.setMustChangePassword(false);
                admin.setPasswordChangedAt(Instant.now());
                userRepository.save(admin);
            }
        });
    }
}
