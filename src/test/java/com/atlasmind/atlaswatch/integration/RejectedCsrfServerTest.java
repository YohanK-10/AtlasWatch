package com.atlasmind.atlaswatch.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.atlasmind.atlaswatch.config.JwtAuthFilter;
import com.atlasmind.atlaswatch.config.SecurityConfiguration;
import com.atlasmind.atlaswatch.controller.AuthController;
import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.service.AuthService;
import com.atlasmind.atlaswatch.service.JwtService;
import com.atlasmind.atlaswatch.service.RefreshTokenService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Uses a real server on purpose. A rejected CSRF token makes Tomcat forward the
 * request to /error, which goes through security a second time. MockMvc skips
 * that step, so it cannot show which status the browser really receives.
 */
@SpringBootTest(
        classes = RejectedCsrfServerTest.WebOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RejectedCsrfServerTest {

    @Configuration
    @Import({SecurityConfiguration.class, JwtAuthFilter.class, AuthController.class})
    @ImportAutoConfiguration({
            ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, ErrorMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class, SecurityAutoConfiguration.class,
            SecurityFilterAutoConfiguration.class})
    static class WebOnly {
    }

    @LocalServerPort private int port;

    @MockitoBean private AuthService authService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private RefreshTokenService refreshTokenService;
    @MockitoBean private AuthenticationProvider authenticationProvider;
    @MockitoBean private UserDetailsService userDetailsService;

    @ParameterizedTest
    @ValueSource(strings = {"/auth/refresh", "/api/reviews"})
    void staleCsrfTokenIsForbiddenSoTheFrontendFetchesANewOne(String path) throws Exception {
        assertEquals(403, post(path, "stale"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/auth/refresh", "/api/reviews"})
    void currentCsrfTokenWithoutLoginIsUnauthorizedSoTheFrontendRenews(String path) throws Exception {
        assertEquals(401, post(path, "current"));
    }

    /** If signed-in requests replaced the token, two changes sent at the same moment would cancel each other. */
    @Test
    void signedInRequestsKeepTheSameCsrfToken() throws Exception {
        User user = new User("alice", "alice@example.com", "encoded");
        user.setEnable(true);
        when(jwtService.extractUsername("good")).thenReturn("alice");
        when(userDetailsService.loadUserByUsername("alice")).thenReturn(user);
        when(jwtService.isTokenValid("good", user)).thenReturn(true);
        String cookie = csrfToken();

        HttpResponse<Void> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/logout"))
                        .header("Cookie", "jwt=good; XSRF-TOKEN=" + cookie)
                        .header("X-XSRF-TOKEN", maskedCsrfToken)
                        .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding());

        assertEquals(200, response.statusCode());
        assertTrue(response.headers().allValues("Set-Cookie").stream().noneMatch(c -> c.startsWith("XSRF-TOKEN")),
                "the CSRF cookie should not change");
    }

    private int post(String path, String csrfHeader) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=" + csrfToken())
                .header("X-XSRF-TOKEN", csrfHeader.equals("current") ? maskedCsrfToken : csrfHeader)
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String maskedCsrfToken;

    private String csrfToken() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/csrf")).build(),
                HttpResponse.BodyHandlers.ofString());
        maskedCsrfToken = response.body().replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
        String cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        return cookie.replaceAll("XSRF-TOKEN=([^;]+);.*", "$1");
    }
}
