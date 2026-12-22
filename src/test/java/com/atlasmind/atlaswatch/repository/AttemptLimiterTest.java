package com.atlasmind.atlaswatch.repository;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.atlasmind.atlaswatch.exceptions.TooManyAttemptsException;
import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.service.AttemptLimiter;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Runs against real PostgreSQL because the guarantees come from its row locks and its lower(). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(AttemptLimiter.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers(disabledWithoutDocker = true)
class AttemptLimiterTest {

    private static final String HOME = "203.0.113.7";
    private static final String ELSEWHERE = "198.51.100.9";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired private AttemptLimiter limiter;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM attempt_counter");
        users.deleteAll();
    }

    @Test
    void parallelGuessesCannotExceedTheLimit() throws Exception {
        Callable<Boolean> guess = () -> loginAllowed("id-1", HOME);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            int allowed = 0;
            for (Future<Boolean> result : pool.invokeAll(Collections.nCopies(60, guess))) {
                allowed += result.get() ? 1 : 0;
            }
            assertEquals(10, allowed);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aStrangersGuessesDoNotLockOutTheOwner() {
        for (int i = 0; i < 20; i++) loginAllowed("id-1", ELSEWHERE);

        assertDoesNotThrow(() -> limiter.claimLogin("id-1", HOME));
    }

    @Test
    void oneAddressCannotWorkThroughManyAccounts() {
        int allowed = 0;
        for (int i = 0; i < 80; i++) allowed += loginAllowed("id-" + i, HOME) ? 1 : 0;

        assertEquals(50, allowed);
    }

    @Test
    void oneAccountCannotBeGuessedFromManyAddresses() {
        int allowed = 0;
        for (int i = 0; i < 130; i++) allowed += loginAllowed("id-1", "198.51.100." + i) ? 1 : 0;

        assertEquals(100, allowed);
    }

    @Test
    void addressesInOneIpv6BlockCountTogether() {
        int allowed = 0;
        for (int i = 1; i <= 20; i++) allowed += loginAllowed("id-1", "2001:db8:1:2::" + i) ? 1 : 0;

        assertEquals(10, allowed);
        assertDoesNotThrow(() -> limiter.claimLogin("id-1", "2001:db8:1:3::1"));
    }

    @Test
    void successfulLoginsNeverUseUpTheLimit() {
        for (int i = 0; i < 150; i++) {
            limiter.claimLogin("id-1", HOME);
            limiter.loginSucceeded("id-1", HOME);
        }
    }

    @Test
    void theLimitEndsAfterTheWindow() {
        for (int i = 0; i < 11; i++) loginAllowed("id-1", HOME);
        assertThrows(TooManyAttemptsException.class, () -> limiter.claimLogin("id-1", HOME));

        jdbc.update("UPDATE attempt_counter SET since = since - INTERVAL '16 minutes'");
        assertDoesNotThrow(() -> limiter.claimLogin("id-1", HOME));
    }

    @Test
    void oneInboxGetsFiveCodesAnHourAndFailedDeliveriesAreNotCounted() {
        limiter.claimEmail("alice@example.com", HOME);
        limiter.emailFailed("alice@example.com", HOME);
        for (int i = 0; i < 5; i++) limiter.claimEmail("alice@example.com", HOME);

        assertThrows(TooManyAttemptsException.class, () -> limiter.claimEmail("Alice@Example.com", ELSEWHERE));
        assertDoesNotThrow(() -> limiter.claimEmail("bob@example.com", HOME));
    }

    @Test
    void oldCountersAreDeleted() {
        limiter.claimLogin("id-1", HOME);
        jdbc.update("UPDATE attempt_counter SET since = since - INTERVAL '3 hours'");
        limiter.claimLogin("id-2", ELSEWHERE);

        limiter.deleteOldCounters();

        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM attempt_counter", Integer.class));
    }

    @Test
    void emailLookupIgnoresCapitalsButPrefersAnExactMatch() {
        User older = users.save(user("one", "Alice@Example.com"));
        assertEquals(older.getId(), users.findByEmail("alice@example.com").orElseThrow().getId());

        User exact = users.save(user("two", "alice@example.com"));
        assertEquals(exact.getId(), users.findByEmail("alice@example.com").orElseThrow().getId());
        assertEquals(older.getId(), users.findByEmail("Alice@Example.com").orElseThrow().getId());
    }

    private boolean loginAllowed(String account, String address) {
        try {
            limiter.claimLogin(account, address);
            return true;
        } catch (TooManyAttemptsException refused) {
            return false;
        }
    }

    private static User user(String name, String email) {
        User created = new User(name, email, "encoded");
        created.setEnable(true);
        return created;
    }
}
