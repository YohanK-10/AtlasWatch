package com.atlasmind.atlaswatch.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.atlasmind.atlaswatch.models.User;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Runs against real PostgreSQL because the guarantee is the database's row lock. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers(disabledWithoutDocker = true)
class CodeAttemptLimitTest {

    private static final int MAX = 10;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired private UserRepository users;

    private final LocalDateTime now = LocalDateTime.now();
    private User user;

    @BeforeEach
    void createUser() {
        User created = new User("alice", "alice@example.com", "encoded");
        created.setEnable(true);
        user = users.save(created);
    }

    @AfterEach
    void removeUser() {
        users.deleteAll();
    }

    @Test
    void parallelGuessesCannotExceedTheLimit() throws Exception {
        List<Callable<Integer>> guesses = IntStream.range(0, 100)
                .<Callable<Integer>>mapToObj(i -> () -> claimAt(now)).toList();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            int allowed = 0;
            for (Future<Integer> guess : pool.invokeAll(guesses)) {
                allowed += guess.get();
            }
            assertEquals(MAX, allowed);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void savingTheUserDoesNotHandGuessesBack() {
        for (int i = 0; i < MAX; i++) {
            assertEquals(1, claimAt(now));
        }
        user.setPasswordResetCode("654321");
        users.save(user);

        assertEquals(0, claimAt(now));
    }

    @Test
    void guessesReturnAfterTheWindowOrACorrectCode() {
        for (int i = 0; i < MAX; i++) {
            claimAt(now);
        }
        assertEquals(0, claimAt(now.plusMinutes(59)));
        assertEquals(1, claimAt(now.plusMinutes(61)));

        users.resetCodeAttempts(user.getId());
        for (int i = 0; i < MAX; i++) {
            assertEquals(1, claimAt(now));
        }
    }

    private int claimAt(LocalDateTime time) {
        return users.claimCodeAttempt(user.getId(), MAX, time, time.minusHours(1));
    }
}
