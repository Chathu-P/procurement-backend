package com.example.procurement_backend.auth.service;

public sealed interface AuthNotificationEvent {
    record AccountSetup(String email, String rawToken) implements AuthNotificationEvent {}
    record PasswordReset(String email, String rawToken) implements AuthNotificationEvent {}
}
