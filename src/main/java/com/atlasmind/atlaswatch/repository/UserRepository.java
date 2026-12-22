package com.atlasmind.atlaswatch.repository;

import com.atlasmind.atlaswatch.models.User;
import java.util.Optional;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

// You can create custom queries as well with @QUERY
// Usually spring writes the SQL query for me!!
@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username); // Find user given username.
    Optional<User> findByEmail(String email);// Find user given email address.
    Optional<User> findByVerificationCode(String verificationCode); // Check if the given verification code is correct.

    /**
     * Uses up one guess at an emailed code. Returns 1 if the guess may proceed, or 0
     * when the account has used all its guesses in the current window.
     *
     * This is a single UPDATE so that guesses sent in parallel cannot all read the
     * same old count. The columns are deliberately not mapped on User: saving a user
     * would otherwise write back a stale count and hand guesses back.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE users
            SET code_attempts = CASE
                    WHEN code_attempts_since IS NULL OR code_attempts_since <= :windowStart THEN 1
                    ELSE code_attempts + 1 END,
                code_attempts_since = CASE
                    WHEN code_attempts_since IS NULL OR code_attempts_since <= :windowStart THEN :now
                    ELSE code_attempts_since END
            WHERE id = :userId
              AND (code_attempts_since IS NULL
                   OR code_attempts_since <= :windowStart
                   OR code_attempts < :maxAttempts)
            """)
    int claimCodeAttempt(
            @Param("userId") Long userId,
            @Param("maxAttempts") int maxAttempts,
            @Param("now") LocalDateTime now,
            @Param("windowStart") LocalDateTime windowStart);

    /** Gives the account a fresh allowance after a correct code. */
    @Modifying
    @Transactional
    @Query(nativeQuery = true,
            value = "UPDATE users SET code_attempts = 0, code_attempts_since = NULL WHERE id = :userId")
    int resetCodeAttempts(@Param("userId") Long userId);
}

