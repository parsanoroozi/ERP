package com.erp.core;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.security.Access;
import com.erp.security.JwtService;
import com.erp.security.LoginThrottle;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.SecureRandom;
import java.util.*;

@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {
    private final Db db;
    private final JwtService jwt;
    private final PasswordEncoder encoder;
    private final LoginThrottle throttle;

    public record Login(String username, String password) {}
    public record PasswordChange(String current, String next) {}

    /** Compared against when the username doesn't exist, so response time doesn't reveal which usernames are real. */
    private static final String NO_USER_HASH = "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5BWhZ6OyY4sCwV2eF1ObH4E6Sg7yK";

    @PostMapping("/auth/login")
    public Map<String, Object> login(@RequestBody Login in, HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        throttle.check(in.username(), ip);
        var user = db.find("SELECT * FROM app_user WHERE username = :u AND active", "u", in.username());
        String hash = user.isPresent() ? (String) user.get().get("passwordHash") : NO_USER_HASH;
        boolean matches = encoder.matches(in.password() == null ? "" : in.password(), hash);
        if (user.isEmpty() || !matches) {
            throttle.failed(in.username(), ip);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "نام کاربری یا رمز عبور اشتباه است");
        }
        throttle.succeeded(in.username(), ip);
        return Map.of("token", jwt.issue(in.username(), (String) user.get().get("role")), "user", me(user.get()));
    }

    @GetMapping("/auth/me")
    public Map<String, Object> me() {
        return me(db.one("SELECT * FROM app_user WHERE username = :u", "u", Db.currentUser()));
    }

    private Map<String, Object> me(Map<String, Object> u) {
        Map<String, Object> out = new LinkedHashMap<>(u);
        out.remove("passwordHash");
        out.put("warehouseIds", warehouses(u.get("id")));
        return out;
    }

    private List<Object> warehouses(Object userId) {
        return db.list("SELECT warehouse_id FROM user_warehouse WHERE user_id = :u", "u", userId).stream().map(r -> r.get("warehouseId")).toList();
    }

    @PostMapping("/auth/password")
    public void changePassword(@RequestBody PasswordChange in) {
        var u = db.one("SELECT * FROM app_user WHERE username = :u", "u", Db.currentUser());
        if (in.current() == null || !encoder.matches(in.current(), (String) u.get("passwordHash"))) throw ApiException.bad("رمز فعلی اشتباه است");
        if (in.next() == null || in.next().length() < 8) throw ApiException.bad("رمز جدید باید حداقل ۸ کاراکتر باشد");
        db.update("app_user", u.get("id"), "password_hash", encoder.encode(in.next()));
    }

    /** Names of active users, for the "responsible" dropdown on parties. */
    @GetMapping("/users/names")
    public List<Map<String, Object>> names() {
        return db.list("SELECT id, full_name FROM app_user WHERE active ORDER BY id");
    }

    @GetMapping("/users")
    @PreAuthorize(Access.ADMIN)
    public List<Map<String, Object>> users() {
        var rows = db.list("SELECT id, username, full_name, role, active, created_at FROM app_user ORDER BY id");
        rows.forEach(r -> r.put("warehouseIds", warehouses(r.get("id"))));
        return rows;
    }

    @PostMapping("/users")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Map<String, Object> createUser(@RequestBody Map<String, Object> in) {
        String pw = (String) in.get("password");
        if (pw == null || pw.length() < 8) throw ApiException.bad("رمز عبور باید حداقل ۸ کاراکتر باشد");
        long id = db.insert("app_user", "username", in.get("username"), "full_name", in.get("fullName"), "role", in.get("role"),
                "password_hash", encoder.encode(pw));
        setWarehouses(id, in);
        return Map.of("id", id);
    }

    @PutMapping("/users/{id}")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public void updateUser(@PathVariable long id, @RequestBody Map<String, Object> in) {
        Map<String, Object> v = new HashMap<>(Db.params("full_name", in.get("fullName"), "role", in.get("role"), "active", in.getOrDefault("active", true)));
        String pw = (String) in.get("password");
        if (pw != null && !pw.isBlank()) {
            if (pw.length() < 8) throw ApiException.bad("رمز عبور باید حداقل ۸ کاراکتر باشد");
            v.put("password_hash", encoder.encode(pw));
        }
        db.update("app_user", id, v);
        setWarehouses(id, in);
    }

    @SuppressWarnings("unchecked")
    private void setWarehouses(long userId, Map<String, Object> in) {
        db.exec("DELETE FROM user_warehouse WHERE user_id = :u", "u", userId);
        for (Object w : (List<Object>) in.getOrDefault("warehouseIds", List.of()))
            db.exec("INSERT INTO user_warehouse(user_id, warehouse_id) VALUES (:u, :w)", "u", userId, "w", ((Number) w).longValue());
    }

    /** First run: create the two super admins. The password comes from ERP_INITIAL_ADMIN_PASSWORD or is generated and logged once. */
    @Bean
    CommandLineRunner seedAdmin(@Value("${erp.initial-admin-password}") String initial) {
        return args -> {
            Long n = db.scalar(Long.class, "SELECT count(*) FROM app_user");
            if (n != null && n > 0) return;
            String pw = initial;
            if (pw == null || pw.isBlank()) {
                byte[] b = new byte[9];
                new SecureRandom().nextBytes(b);
                pw = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
                log.warn("Initial password for users 'kian' and 'ceo' (change it after first login): {}", pw);
            }
            db.insert("app_user", "username", "kian", "full_name", "کیان", "role", "SUPER_ADMIN", "password_hash", encoder.encode(pw));
            db.insert("app_user", "username", "ceo", "full_name", "مدیرعامل", "role", "SUPER_ADMIN", "password_hash", encoder.encode(pw));
        };
    }
}
