package com.erp.security;

import com.erp.common.ApiException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginHardeningTest {
    static class MovableClock extends Clock {
        Instant now = Instant.parse("2026-11-05T08:00:00Z");
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    final MovableClock clock = new MovableClock();
    final LoginThrottle throttle = new LoginThrottle(5, 15, clock);

    void fail(String user, String ip, int times) {
        for (int i = 0; i < times; i++) throttle.failed(user, ip);
    }

    @Test
    void blocksAtTheLimitOnly() {
        fail("kian", "10.0.0.1", 4);
        assertThatCode(() -> throttle.check("kian", "10.0.0.1")).doesNotThrowAnyException();
        fail("kian", "10.0.0.1", 1);
        assertThatThrownBy(() -> throttle.check("kian", "10.0.0.1")).isInstanceOf(ApiException.class);
    }

    @Test
    void usernameCaseDoesNotEscapeTheBlock() {
        fail("kian", "10.0.0.1", 5);
        assertThatThrownBy(() -> throttle.check(" KIAN ", "10.0.0.1")).isInstanceOf(ApiException.class);
    }

    @Test
    void attackerElsewhereCannotLockOutTheOffice() {
        fail("kian", "203.0.113.9", 5);
        assertThatCode(() -> throttle.check("kian", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void oneIpGuessingManyUsernamesIsBlocked() {
        for (int i = 0; i < 30; i++) throttle.failed("user" + i, "203.0.113.9");
        assertThatThrownBy(() -> throttle.check("someone-new", "203.0.113.9")).isInstanceOf(ApiException.class);
        assertThatCode(() -> throttle.check("someone-new", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void blockEndsAfterTheWindow() {
        fail("kian", "10.0.0.1", 5);
        clock.now = clock.now.plus(Duration.ofMinutes(15));
        assertThatThrownBy(() -> throttle.check("kian", "10.0.0.1")).isInstanceOf(ApiException.class);
        clock.now = clock.now.plus(Duration.ofSeconds(1));
        assertThatCode(() -> throttle.check("kian", "10.0.0.1")).doesNotThrowAnyException();
        // The old count is gone too: one more mistake must not block again.
        throttle.failed("kian", "10.0.0.1");
        assertThatCode(() -> throttle.check("kian", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void successClearsTheUsernameCount() {
        fail("kian", "10.0.0.1", 4);
        throttle.succeeded("kian", "10.0.0.1");
        fail("kian", "10.0.0.1", 4);
        assertThatCode(() -> throttle.check("kian", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void productionGuardRejectsDevelopmentDefaults() {
        assertThat(ProductionGuard.problems("change-this-to-a-long-random-string-at-least-32-chars", "erp", "Dev-Only-Admin-1405", "http://localhost:5173")).hasSize(4);
        assertThat(ProductionGuard.problems("short", "", null, "https://erp.example.com")).hasSize(2);
        assertThat(ProductionGuard.problems("k7Gd92nXq4LmPz81VtRb6YwE3sHf05Ja", "a-real-password", "", "https://erp.example.com")).isEmpty();
    }
}
