package com.atlasmind.atlaswatch.integration;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlasmind.atlaswatch.config.JwtAuthFilter;
import com.atlasmind.atlaswatch.config.SecurityConfiguration;
import com.atlasmind.atlaswatch.controller.AuthController;
import com.atlasmind.atlaswatch.controller.ReviewController;
import com.atlasmind.atlaswatch.models.RefreshToken;
import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.service.AuthService;
import com.atlasmind.atlaswatch.service.JwtService;
import com.atlasmind.atlaswatch.service.RefreshTokenService;
import com.atlasmind.atlaswatch.service.ReviewService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import jakarta.servlet.http.Cookie;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The browser drops the access cookie when it expires and then relies on the
 * API answering 401, which is the only status that makes lib/api.ts refresh.
 */
@WebMvcTest({AuthController.class, ReviewController.class})
@Import({SecurityConfiguration.class, JwtAuthFilter.class})
class ExpiredSessionWebTest {

    private static final Cookie REFRESH_COOKIE = new Cookie("refreshToken", "still-valid");
    private static final String REVIEW = "{\"tmdbId\":550,\"rating\":9}";

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AuthService authService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private RefreshTokenService refreshTokenService;
    @MockitoBean private ReviewService reviewService;
    @MockitoBean private AuthenticationProvider authenticationProvider;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void readWithoutAccessCookieIsUnauthorizedNotForbidden() throws Exception {
        mockMvc.perform(get("/api/watchlist").cookie(REFRESH_COOKIE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void writeWithoutAccessCookieIsUnauthorizedNotForbidden() throws Exception {
        mockMvc.perform(post("/api/reviews").with(csrf()).cookie(REFRESH_COOKIE)
                        .contentType(MediaType.APPLICATION_JSON).content(REVIEW))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(reviewService);
    }

    @Test
    void writeWithoutCsrfTokenStaysForbidden() throws Exception {
        mockMvc.perform(post("/api/reviews").cookie(REFRESH_COOKIE)
                        .contentType(MediaType.APPLICATION_JSON).content(REVIEW))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownReviewLookupRequiresLoginWhileOtherReviewsStayPublic() throws Exception {
        mockMvc.perform(get("/api/reviews/movie/550/mine")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reviews/movie/550")).andExpect(status().isOk());
    }

    @Test
    void expiredAccessTokenDoesNotBlockTheRefreshThatWouldReplaceIt() throws Exception {
        User user = new User("alice", "alice@example.com", "encoded");
        RefreshToken current = new RefreshToken(1L, "still-valid", LocalDateTime.now().plusHours(1), user, false);
        RefreshToken next = new RefreshToken(2L, "next", LocalDateTime.now().plusHours(1), user, false);
        when(jwtService.extractUsername("expired")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        when(jwtService.generateToken(user)).thenReturn("new-access");
        when(jwtService.getExpirationTime()).thenReturn(1_800_000L);
        when(refreshTokenService.findByToken("still-valid")).thenReturn(current);
        when(refreshTokenService.rotateRefreshToken(current)).thenReturn(next);
        when(refreshTokenService.getRefreshExpirationTimeMs()).thenReturn(3_600_000L);

        mockMvc.perform(post("/auth/refresh").with(csrf()).cookie(new Cookie("jwt", "expired"), REFRESH_COOKIE))
                .andExpect(status().isOk())
                .andExpect(cookie().value("jwt", "new-access"));
    }

    @Test
    void unreadableAccessTokenIsTreatedAsSignedOut() throws Exception {
        when(jwtService.extractUsername("garbage")).thenThrow(new MalformedJwtException("bad"));

        mockMvc.perform(get("/api/reviews/movie/550").cookie(new Cookie("jwt", "garbage")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/watchlist").cookie(new Cookie("jwt", "garbage")))
                .andExpect(status().isUnauthorized());
    }
}
