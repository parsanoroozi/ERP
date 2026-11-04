package com.erp.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;

@Slf4j
@Service
public class JwtService {
    private final SecretKey key;
    private final int hours;

    public JwtService(@Value("${erp.jwt-secret}") String secret, @Value("${erp.jwt-hours}") int hours) {
        String s = secret;
        if (s == null || s.length() < 32) {
            byte[] b = new byte[48];
            new SecureRandom().nextBytes(b);
            s = Base64.getEncoder().encodeToString(b);
            log.warn("ERP_JWT_SECRET is not set; using a random key, so logins end when the server restarts");
        }
        this.key = Keys.hmacShaKeyFor(s.getBytes(StandardCharsets.UTF_8));
        this.hours = hours;
    }

    public String issue(String username, String role) {
        Instant now = Instant.now();
        return Jwts.builder().subject(username).claim("role", role).issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(hours, ChronoUnit.HOURS))).signWith(key).compact();
    }

    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }
}
