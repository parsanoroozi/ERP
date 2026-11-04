package com.erp.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** With ERP_PRODUCTION=true the server refuses to start on the development defaults from .env.example. */
@Component
public class ProductionGuard {
    @Value("${erp.production}") boolean production;
    @Value("${erp.jwt-secret}") String jwtSecret;
    @Value("${spring.datasource.password}") String dbPassword;
    @Value("${erp.initial-admin-password}") String initialPassword;
    @Value("${erp.cors-origins}") String corsOrigins;

    @PostConstruct
    void check() {
        if (!production) return;
        List<String> problems = problems(jwtSecret, dbPassword, initialPassword, corsOrigins);
        if (!problems.isEmpty()) throw new IllegalStateException("Unsafe production settings: " + String.join("; ", problems));
    }

    static List<String> problems(String jwtSecret, String dbPassword, String initialPassword, String corsOrigins) {
        List<String> out = new ArrayList<>();
        if (jwtSecret == null || jwtSecret.length() < 32 || jwtSecret.contains("change-this")) out.add("set ERP_JWT_SECRET to a new random value of at least 32 characters");
        if (dbPassword == null || dbPassword.isBlank() || dbPassword.equals("erp")) out.add("set ERP_DB_PASSWORD to a new password");
        if (initialPassword != null && initialPassword.contains("Dev-Only")) out.add("set ERP_INITIAL_ADMIN_PASSWORD to a new password, or leave it empty to generate one");
        if (corsOrigins != null && corsOrigins.contains("localhost")) out.add("set ERP_CORS to the real site address");
        return out;
    }
}
