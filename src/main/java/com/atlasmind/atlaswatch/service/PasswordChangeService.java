package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.repository.RefreshTokenRepository;
import com.atlasmind.atlaswatch.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saves a new password and signs the account out everywhere, as one step. */
@Service
@RequiredArgsConstructor
public class PasswordChangeService {
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    @Transactional
    public void changePassword(User user, String encodedPassword) {
        user.setPassword(encodedPassword);
        // JWTs record whole seconds, so a finer time would refuse a sign-in made right after the reset.
        user.setPasswordChangedAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        // Flushed first: this locks the user row, so a renewal running at the same
        // moment has either finished (and is revoked below) or finds its token revoked.
        userRepository.saveAndFlush(user);
        refreshTokenRepository.revokeAllForUser(user.getId());
    }
}
