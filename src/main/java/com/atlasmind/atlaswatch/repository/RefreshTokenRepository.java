package com.atlasmind.atlaswatch.repository;

import com.atlasmind.atlaswatch.models.RefreshToken;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
    Optional<RefreshToken> findByToken(String token);

    /**
     * Uses up a token. Returns 1 for the one caller that may exchange it and 0 for
     * everyone else. A single UPDATE, so parallel requests cannot all see it as unused.
     */
    @Modifying
    @Transactional
    @Query("UPDATE RefreshToken t SET t.revoked = true "
            + "WHERE t.id = :id AND t.revoked = false AND t.expiryTime > :now")
    int revokeIfActive(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying
    @Transactional
    @Query("UPDATE RefreshToken t SET t.revoked = true WHERE t.user.id = :userId AND t.revoked = false")
    int revokeAllForUser(@Param("userId") Long userId);
}

