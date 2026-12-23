package com.atlasmind.atlaswatch.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.atlasmind.atlaswatch.exceptions.ValidationOfRefreshTokenException;
import com.atlasmind.atlaswatch.models.RefreshToken;
import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.service.JwtService;
import com.atlasmind.atlaswatch.service.PasswordChangeService;
import com.atlasmind.atlaswatch.service.RefreshTokenService;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Runs against real PostgreSQL because "only once" is decided by the database's row lock. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({RefreshTokenService.class, PasswordChangeService.class, JwtService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers(disabledWithoutDocker = true)
class SessionRevocationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        registry.add("security.jwt.publicKey", () -> encode(keys.getPublic().getEncoded()));
        registry.add("security.jwt.privateKey", () -> encode(keys.getPrivate().getEncoded()));
        registry.add("security.jwt.refreshExpirationTime", () -> "86400000");
    }

    private static String encode(byte[] key) {
        return Base64.getEncoder().encodeToString(key);
    }

    @Autowired private UserRepository users;
    @Autowired private RefreshTokenRepository tokens;
    @Autowired private RefreshTokenService refreshTokens;
    @Autowired private PasswordChangeService passwordChanges;
    @Autowired private JwtService jwt;

    private User user;

    @BeforeEach
    void createUser() {
        user = users.save(enabledUser("alice"));
    }

    @AfterEach
    void removeEverything() {
        tokens.deleteAll();
        users.deleteAll();
    }

    @Test
    void oneTokenCanBeExchangedOnlyOnceEvenInParallel() throws Exception {
        RefreshToken token = refreshTokens.createRefreshToken(user);
        // Every request has already read the token as valid, which is what a real race looks like.
        Callable<Boolean> exchange = () -> {
            try {
                refreshTokens.rotateRefreshToken(token);
                return true;
            } catch (ValidationOfRefreshTokenException refused) {
                return false;
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            int exchanged = 0;
            for (Future<Boolean> result : pool.invokeAll(Collections.nCopies(40, exchange))) {
                exchanged += result.get() ? 1 : 0;
            }
            assertEquals(1, exchanged);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, activeTokens());
    }

    @Test
    void changingThePasswordEndsEverySessionOfThatAccountOnly() throws Exception {
        User bob = users.save(enabledUser("bob"));
        RefreshToken phone = refreshTokens.createRefreshToken(user);
        RefreshToken laptop = refreshTokens.createRefreshToken(user);
        refreshTokens.createRefreshToken(bob);
        String oldAccessToken = jwt.generateToken(user);
        Thread.sleep(1100); // access tokens record their issue time in whole seconds

        passwordChanges.changePassword(user, "new-encoded");

        for (RefreshToken old : List.of(phone, laptop)) {
            assertThrows(ValidationOfRefreshTokenException.class, () -> refreshTokens.rotateRefreshToken(old));
        }
        assertEquals(1, activeTokens(), "the other account stays signed in");
        User saved = users.findById(user.getId()).orElseThrow();
        assertEquals("new-encoded", saved.getPassword());
        assertFalse(jwt.isTokenValid(oldAccessToken, saved));
        assertTrue(jwt.isTokenValid(jwt.generateToken(saved), saved), "a sign-in right after the change works");
    }

    private long activeTokens() {
        return tokens.findAll().stream().filter(token -> !token.isRevoked()).count();
    }

    private static User enabledUser(String name) {
        User created = new User(name, name + "@example.com", "encoded");
        created.setEnable(true);
        return created;
    }
}
