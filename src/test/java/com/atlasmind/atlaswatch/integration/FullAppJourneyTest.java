package com.atlasmind.atlaswatch.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.atlasmind.atlaswatch.repository.GenreRepository;
import com.atlasmind.atlaswatch.repository.KeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieGenreRepository;
import com.atlasmind.atlaswatch.repository.MovieKeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieRepository;
import com.atlasmind.atlaswatch.service.EvaluationCatalogDataset;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Uses AtlasWatch the way a person's browser does: real HTTP requests and cookies
 * against the real server, PostgreSQL, and Redis. Only the two outside services
 * are stand-ins: TMDB is a small local server, and emails are caught, not sent.
 *
 * Nothing inside the application is mocked, so a broken login, query, permission
 * check, or database mapping fails here even when the focused tests still pass.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class FullAppJourneyTest {

    private static final String PASSWORD = "StrongPass1!";
    private static final int FILM = 900001;
    private static final Pattern EMAILED_CODE = Pattern.compile(">\\s*(\\d{6})\\s*<");
    private static final ObjectMapper JSON = new ObjectMapper();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");
    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:8.0.6-alpine3.21").withExposedPorts(6379);

    /** What TMDB currently calls each film. A film missing here does not exist. */
    private static final Map<Integer, String> TMDB_TITLES = new ConcurrentHashMap<>();
    private static HttpServer tmdb;

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate database;
    @Autowired private MovieRepository movies;
    @Autowired private GenreRepository genres;
    @Autowired private KeywordRepository keywords;
    @Autowired private MovieGenreRepository movieGenres;
    @Autowired private MovieKeywordRepository movieKeywords;
    @Autowired private TransactionTemplate transactions;
    @MockitoBean private JavaMailSender mail;

    private final Map<String, String> inbox = new ConcurrentHashMap<>();

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) throws Exception {
        tmdb = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        tmdb.createContext("/", exchange -> {
            Matcher film = Pattern.compile("/movie/(\\d+)").matcher(exchange.getRequestURI().getPath());
            String title = film.matches() ? TMDB_TITLES.get(Integer.valueOf(film.group(1))) : null;
            byte[] body = (title == null ? "{}" : filmDetails(film.group(1), title)).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(title == null ? 404 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        tmdb.start();

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        Map<String, Object> values = Map.ofEntries(
                Map.entry("spring.datasource.url", POSTGRES.getJdbcUrl()),
                Map.entry("spring.datasource.username", POSTGRES.getUsername()),
                Map.entry("spring.datasource.password", POSTGRES.getPassword()),
                Map.entry("spring.data.redis.host", REDIS.getHost()),
                Map.entry("spring.data.redis.port", REDIS.getMappedPort(6379)),
                Map.entry("security.jwt.publicKey", Base64.getEncoder().encodeToString(keys.getPublic().getEncoded())),
                Map.entry("security.jwt.privateKey", Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded())),
                Map.entry("security.jwt.publicKeyPath", ""),
                Map.entry("security.jwt.privateKeyPath", ""),
                Map.entry("security.jwt.refreshExpirationTime", 86_400_000),
                Map.entry("tmdb.api.base-url", "http://127.0.0.1:" + tmdb.getAddress().getPort()),
                Map.entry("tmdb.api.token", "test"),
                Map.entry("MAIL_HOST", "localhost"),
                Map.entry("EMAIL", "test@example.com"),
                Map.entry("EMAIL_PASSWORD", "test"),
                Map.entry("CLIENT_ID", "test"),
                Map.entry("CLIENT_SECRET", "test"),
                Map.entry("atlaswatch.catalog.ingestion.enabled", false),
                Map.entry("atlaswatch.catalog.metadata-backfill.run-on-startup", false)
        );
        values.forEach((name, value) -> registry.add(name, () -> value));
    }

    @AfterAll
    static void stopTmdb() {
        tmdb.stop(0);
    }

    @BeforeEach
    void prepare() throws Exception {
        when(mail.createMimeMessage()).thenAnswer(call -> new MimeMessage((Session) null));
        doAnswer(call -> {
            deliver(call.getArgument(0));
            return null;
        }).when(mail).send(any(MimeMessage.class));

        TMDB_TITLES.put(FILM, "The Lighthouse Keeper");
        if (movies.count() < 500) {
            EvaluationCatalogDataset.Dataset catalog =
                    EvaluationCatalogDataset.read(JSON, EvaluationCatalogDataset.RESOURCE_PATH);
            transactions.executeWithoutResult(status -> EvaluationCatalogDataset.seed(
                    catalog, movies, genres, keywords, movieGenres, movieKeywords));
        }
    }

    @Test
    void anAccountWorksOnlyWithTheEmailedCodeAndTheRightPassword() throws Exception {
        Browser alice = new Browser();
        assertEquals(201, alice.register("alice").status());
        assertEquals(403, alice.logIn("alice", PASSWORD).status(), "Unverified accounts cannot sign in");

        String code = inbox.get("alice@example.com");
        assertEquals(400, alice.verify("alice", otherCode(code)).status());
        assertEquals(403, alice.logIn("alice", PASSWORD).status(), "A wrong code must not verify the account");
        assertEquals(200, alice.verify("alice", code).status());

        assertEquals(401, alice.logIn("alice", "WrongPass1!").status());
        assertEquals(401, alice.get("/api/watchlist").status(), "A failed sign-in must not open private pages");

        assertEquals(200, alice.logIn("alice", PASSWORD).status());
        assertEquals(200, alice.get("/api/watchlist").status());
    }

    @Test
    void privatePagesNeedASignIn() throws Exception {
        Browser visitor = new Browser();
        assertEquals(401, visitor.get("/api/watchlist").status());
        assertEquals(401, visitor.post("/api/watchlist", "{\"tmdbId\":%d}".formatted(FILM)).status());
        assertEquals(401, visitor.post("/api/reviews", review(9)).status());
        assertEquals(401, visitor.post("/api/recommendations", mix("comforting", "a")).status());
        assertEquals(200, visitor.get("/api/movies/" + FILM).status(), "Films stay public");
    }

    @Test
    void aRenewalTokenStopsWorkingOnceItIsUsedSignedOutOrExpired() throws Exception {
        Browser renewed = signedIn("rita");
        String first = renewed.refreshToken();
        assertEquals(200, renewed.post("/auth/refresh", null).status());
        assertEquals(200, renewed.get("/api/watchlist").status());
        assertNotEquals(first, renewed.refreshToken());
        assertRefused(first, "already used");

        String second = renewed.refreshToken();
        assertEquals(200, renewed.post("/auth/logout", null).status());
        assertEquals(401, renewed.get("/api/watchlist").status());
        assertRefused(second, "signed out");

        String old = signedIn("oscar").refreshToken();
        assertEquals(1, database.update(
                "update refresh_token set expiry_time = now() - interval '2 days' where token = ?", old));
        assertRefused(old, "expired");
    }

    @Test
    void aPasswordResetReplacesTheOldPasswordAndEndsOldSessions() throws Exception {
        Browser intruder = signedIn("petra");
        // Sign-in times are kept in whole seconds, so the reset must fall in a later one.
        Thread.sleep(1100);
        Browser petra = new Browser();
        assertEquals(200, petra.post("/auth/password-reset/request", "{\"email\":\"petra@example.com\"}").status());
        String code = inbox.get("petra@example.com");

        assertEquals(400, petra.resetPassword("petra", otherCode(code), "BrandNew1!").status());
        assertEquals(401, petra.logIn("petra", "BrandNew1!").status());

        assertEquals(200, petra.resetPassword("petra", code, "BrandNew1!").status());
        assertEquals(401, petra.logIn("petra", PASSWORD).status(), "The old password must stop working");
        assertEquals(401, intruder.get("/api/watchlist").status(), "Old sessions must end");
        assertEquals(401, intruder.post("/auth/refresh", null).status(), "Old sessions must not renew");
        assertEquals(200, petra.logIn("petra", "BrandNew1!").status());
        assertEquals(200, petra.get("/api/watchlist").status());
    }

    @Test
    void reviewsKeepTheirRatingAndBelongToTheirAuthor() throws Exception {
        Browser author = signedIn("anna");
        Browser stranger = signedIn("boris");
        author.openFilm(FILM);
        Reply created = author.post("/api/reviews", review(9));
        assertEquals(201, created.status());
        String address = "/api/reviews/" + created.json().get("id").asLong();

        JsonNode mine = author.get("/api/reviews/movie/%d/mine".formatted(FILM)).json();
        assertEquals("anna", mine.get("username").asText(), "The review must belong to the person signed in");
        assertEquals(9, mine.get("rating").asInt());
        assertEquals(9.0, author.get("/api/reviews/movie/%d/summary".formatted(FILM)).json()
                .get("averageRating").asDouble());

        assertEquals(403, stranger.send("PUT", address, review(1)).status());
        assertEquals(403, stranger.send("DELETE", address, null).status());
        assertEquals(9, author.get("/api/reviews/movie/%d/mine".formatted(FILM)).json().get("rating").asInt());

        assertEquals(200, author.send("PUT", address, review(7)).status());
        assertEquals(7, author.get("/api/reviews/movie/%d/mine".formatted(FILM)).json().get("rating").asInt());
        assertTrue(author.send("DELETE", address, null).succeeded());
        assertEquals(0, author.get("/api/reviews/movie/" + FILM).json().size());
    }

    @Test
    void aWatchlistKeepsItsFilmsAndBelongsToItsOwner() throws Exception {
        Browser owner = signedIn("wendy");
        Browser stranger = signedIn("victor");
        owner.openFilm(FILM);
        assertEquals(201, owner.post("/api/watchlist", "{\"tmdbId\":%d}".formatted(FILM)).status());

        JsonNode saved = owner.get("/api/watchlist").json();
        assertEquals(1, saved.size());
        assertEquals(FILM, saved.get(0).get("tmdbId").asInt());
        assertEquals("PLAN_TO_WATCH", saved.get(0).get("status").asText());
        assertEquals(0, stranger.get("/api/watchlist").json().size(), "Other people see only their own list");

        String address = "/api/watchlist/" + saved.get(0).get("id").asLong();
        assertEquals(403, stranger.send("PUT", address + "/status", "{\"status\":\"WATCHED\"}").status());
        assertEquals(403, stranger.send("DELETE", address, null).status());
        assertEquals("PLAN_TO_WATCH", owner.get("/api/watchlist").json().get(0).get("status").asText());

        assertEquals(200, owner.send("PUT", address + "/status", "{\"status\":\"WATCHED\"}").status());
        assertEquals("WATCHED", owner.get("/api/watchlist").json().get(0).get("status").asText());
        assertTrue(owner.send("DELETE", address, null).succeeded());
        assertEquals(0, owner.get("/api/watchlist").json().size());
    }

    @Test
    void filmsAreSavedSearchableAndRefreshedAfterADay() throws Exception {
        int film = 900002;
        TMDB_TITLES.put(film, "Zeppelin Harbour");
        Browser visitor = new Browser();

        JsonNode opened = visitor.get("/api/movies/" + film).json();
        assertEquals("Zeppelin Harbour", opened.get("movieTitle").asText());
        assertEquals(148, opened.get("runtime").asInt());
        assertEquals("Action", opened.get("genres").get(0).asText());

        JsonNode found = visitor.get("/api/movies/local-search?query=zeppelin").json();
        assertEquals(1, found.size());
        assertEquals(film, found.get(0).get("tmdbId").asInt());

        TMDB_TITLES.put(film, "Zeppelin Harbour Restored");
        assertEquals("Zeppelin Harbour", visitor.get("/api/movies/" + film).json().get("movieTitle").asText());
        database.update("update movie set cached_at = now() - interval '3 days' where tmdb_id = ?", film);
        assertEquals("Zeppelin Harbour Restored",
                visitor.get("/api/movies/" + film).json().get("movieTitle").asText());
    }

    @Test
    void anotherMixBringsNewFilmsWithoutTheBrowserListingWhatItShowed() throws Exception {
        Browser viewer = signedIn("mia");
        Set<Integer> shown = new HashSet<>();
        for (int round = 1; round <= 3; round++) {
            Reply picks = viewer.post("/api/recommendations", mix("comforting", "mix-" + round));
            assertEquals(200, picks.status());
            shown.addAll(filmIds(picks));
            assertEquals(round * 5, shown.size(), "Mix " + round + " repeated a film or came back short");
        }
    }

    /**
     * The website keeps one CSRF token, and the server may replace it after a change.
     * An outdated token must be answered with 403, because the website then fetches
     * a new token and retries. A 401 would tell the person to sign in again.
     */
    @Test
    void severalQuickAnswersInARowDoNotSignThePersonOut() throws Exception {
        Browser viewer = signedIn("quinn");
        JsonNode keptToken = viewer.get("/auth/csrf").json();
        for (String mood : List.of("comforting", "tense", "funny", "dark")) {
            Reply reply = viewer.send("POST", "/api/recommendations", mix(mood, "quick"), keptToken);
            if (reply.status() == 403) {
                keptToken = viewer.get("/auth/csrf").json();
                reply = viewer.send("POST", "/api/recommendations", mix(mood, "quick"), keptToken);
            }
            assertEquals(200, reply.status(), "Choosing " + mood);
            assertEquals(5, reply.json().size());
        }
    }

    @Test
    void changesSentAtTheSameMomentAllSucceed() throws Exception {
        Browser viewer = signedIn("sam");
        JsonNode token = viewer.get("/auth/csrf").json();
        List<Integer> films = List.of(900011, 900012, 900013, 900014);
        for (int film : films) {
            TMDB_TITLES.put(film, "Double Bill " + film);
            viewer.openFilm(film);
        }

        ExecutorService clicks = Executors.newFixedThreadPool(films.size());
        try {
            List<Future<Reply>> replies = clicks.invokeAll(films.stream().<Callable<Reply>>map(film ->
                    () -> viewer.send("POST", "/api/watchlist", "{\"tmdbId\":%d}".formatted(film), token)).toList());
            for (Future<Reply> reply : replies) {
                assertEquals(201, reply.get().status(), reply.get().body());
            }
        } finally {
            clicks.shutdownNow();
        }
        assertEquals(films.size(), viewer.get("/api/watchlist").json().size());
    }

    /** Nothing may be saved twice, and no click may look like a crash. */
    @Test
    void doubleClicksSaveOnceAndNeverLookLikeACrash() throws Exception {
        TMDB_TITLES.put(900021, "Click Click");
        Browser viewer = signedIn("dana");
        viewer.openFilm(900021);

        assertEquals(List.of(201, 409, 409, 409), clickAtOnce(viewer, "POST", "/api/reviews",
                "{\"tmdbId\":900021,\"rating\":7}"));
        assertEquals(List.of(201, 409, 409, 409), clickAtOnce(viewer, "POST", "/api/watchlist",
                "{\"tmdbId\":900021}"));
        String saved = "/api/watchlist/" + viewer.get("/api/watchlist").json().get(0).get("id").asLong();
        assertEquals(List.of(204, 404, 404, 404), clickAtOnce(viewer, "DELETE", saved, null));

        assertEquals(List.of(201, 409, 409, 409), clickAtOnce(new Browser(), "POST", "/auth/register",
                "{\"username\":\"erin\",\"email\":\"erin@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)));
    }

    @Test
    void requestsNobodyShouldSendGetAClearAnswer() throws Exception {
        Browser viewer = signedIn("fay");
        Map<String, Integer> reads = Map.of(
                "/api/no/such/page", 404,
                "/api/movies/not-a-number", 400,
                "/api/movies/search", 400,
                "/api/movies/search?query=" + "a".repeat(201), 400,
                "/api/movies/local-search?query=love&size=-1", 200,
                "/api/movies/local-search?query=a%00b", 400,
                "/auth/login", 405);
        for (Map.Entry<String, Integer> read : reads.entrySet()) {
            assertEquals(read.getValue(), viewer.get(read.getKey()).status(), read.getKey());
        }
        List<String> badReviews = List.of("{\"tmdbId\":", "", "{\"tmdbId\":1,\"rating\":\"great\"}");
        for (String body : badReviews) {
            assertEquals(400, viewer.post("/api/reviews", body).status(), body);
        }
        assertEquals(400, viewer.post("/api/recommendations", "{\"moods\":[null]}").status());
    }

    @Test
    void theSignInOfADeletedAccountCountsAsSignedOut() throws Exception {
        Browser gone = signedIn("gil");
        database.update("DELETE FROM refresh_token WHERE user_id = (SELECT id FROM users WHERE username = 'gil')");
        database.update("DELETE FROM users WHERE username = 'gil'");

        assertEquals(401, gone.get("/api/watchlist").status());
        assertEquals(200, gone.get("/api/movies/genres").status(), "Public pages keep working");
    }

    @Test
    void changingAnAnswerChangesTheListForAGuest() throws Exception {
        Browser guest = new Browser();
        Set<Integer> comforting = filmIds(guest.get(guestMix("moods=comforting&refreshToken=a")));
        Set<Integer> dark = filmIds(guest.get(guestMix("moods=dark&refreshToken=a")));
        assertEquals(5, comforting.size());
        assertEquals(5, dark.size());
        dark.retainAll(comforting);
        assertTrue(dark.size() <= 1, "Changing comforting to dark kept " + dark.size() + " of 5 films");

        JsonNode eighties = guest.get(guestMix("moods=any&releaseEras=1980s&refreshToken=a")).json();
        assertEquals(5, eighties.size());
        eighties.forEach(film -> assertTrue(film.get("releaseDate").asText().startsWith("198"), film.toString()));
    }

    private List<Integer> clickAtOnce(Browser browser, String method, String path, String body) throws Exception {
        JsonNode token = browser.get("/auth/csrf").json();
        ExecutorService clicks = Executors.newFixedThreadPool(4);
        try {
            List<Integer> statuses = new ArrayList<>();
            Callable<Reply> click = () -> browser.send(method, path, body, token);
            for (Future<Reply> reply : clicks.invokeAll(List.of(click, click, click, click))) {
                statuses.add(reply.get().status());
            }
            return statuses.stream().sorted().toList();
        } finally {
            clicks.shutdownNow();
        }
    }

    private Browser signedIn(String name) throws Exception {
        Browser browser = new Browser();
        assertEquals(201, browser.register(name).status());
        assertEquals(200, browser.verify(name, inbox.get(name + "@example.com")).status());
        assertEquals(200, browser.logIn(name, PASSWORD).status());
        return browser;
    }

    private void assertRefused(String refreshToken, String why) throws Exception {
        Browser holder = new Browser();
        holder.setCookie("refreshToken", refreshToken);
        assertEquals(401, holder.post("/auth/refresh", null).status(), "Renewal token was " + why);
        assertEquals(401, holder.get("/api/watchlist").status(), "Renewal token was " + why);
    }

    private void deliver(MimeMessage message) throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        message.saveChanges();
        message.writeTo(raw);
        Matcher code = EMAILED_CODE.matcher(raw.toString(StandardCharsets.UTF_8).replace("=\r\n", ""));
        assertTrue(code.find(), "The email should contain a code");
        inbox.put(message.getRecipients(Message.RecipientType.TO)[0].toString(), code.group(1));
    }

    private static String otherCode(String code) {
        return code.equals("123456") ? "654321" : "123456";
    }

    private static String review(int rating) {
        return "{\"tmdbId\":%d,\"rating\":%d,\"reviewText\":\"Seen it twice\"}".formatted(FILM, rating);
    }

    private static String mix(String mood, String token) {
        return "{\"moods\":[\"%s\"],\"limit\":5,\"refreshToken\":\"%s\"}".formatted(mood, token);
    }

    private static String guestMix(String answers) {
        return "/api/recommendations/cold-start?limit=5&" + answers;
    }

    private static Set<Integer> filmIds(Reply reply) throws IOException {
        List<Integer> ids = new ArrayList<>();
        reply.json().forEach(film -> ids.add(film.get("tmdbId").asInt()));
        return new HashSet<>(ids);
    }

    private static String filmDetails(String id, String title) {
        return """
                {"id":%s,"title":"%s","overview":"A quiet story by the sea","runtime":148,
                 "release_date":"2010-07-16","poster_path":"/p.jpg","vote_average":8.4,"vote_count":100,
                 "popularity":9,"genres":[{"id":28,"name":"Action"}],
                 "keywords":{"keywords":[{"id":1,"name":"sea"}]}}
                """.formatted(id, title);
    }

    private record Reply(int status, String body) {
        JsonNode json() throws IOException {
            assertTrue(succeeded(), "Expected success but got " + status + ": " + body);
            return JSON.readTree(body);
        }

        boolean succeeded() {
            return status >= 200 && status < 300;
        }
    }

    /** One person's browser: its own cookies, and a CSRF token on every change. */
    private final class Browser {
        private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        Reply register(String name) throws Exception {
            return post("/auth/register", "{\"username\":\"%1$s\",\"email\":\"%1$s@example.com\",\"password\":\"%2$s\"}"
                    .formatted(name, PASSWORD));
        }

        Reply verify(String name, String code) throws Exception {
            return post("/auth/verify", "{\"email\":\"%s@example.com\",\"verificationCode\":\"%s\"}"
                    .formatted(name, code));
        }

        Reply logIn(String name, String password) throws Exception {
            return post("/auth/login", "{\"loginInfo\":\"%s\",\"password\":\"%s\"}".formatted(name, password));
        }

        Reply resetPassword(String name, String code, String password) throws Exception {
            return post("/auth/password-reset/confirm",
                    "{\"email\":\"%s@example.com\",\"resetCode\":\"%s\",\"newPassword\":\"%s\"}"
                            .formatted(name, code, password));
        }

        /** People save and review from a film's page, and opening it stores the film. */
        void openFilm(int tmdbId) throws Exception {
            assertEquals(200, get("/api/movies/" + tmdbId).status());
        }

        Reply get(String path) throws Exception {
            return exchange(HttpRequest.newBuilder(address(path)).build());
        }

        Reply post(String path, String body) throws Exception {
            return send("POST", path, body);
        }

        Reply send(String method, String path, String body) throws Exception {
            return send(method, path, body, get("/auth/csrf").json());
        }

        Reply send(String method, String path, String body, JsonNode csrf) throws Exception {
            return exchange(HttpRequest.newBuilder(address(path))
                    .header("Content-Type", "application/json")
                    .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                    .method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body))
                    .build());
        }

        String refreshToken() {
            return cookies.getCookieStore().getCookies().stream()
                    .filter(cookie -> cookie.getName().equals("refreshToken"))
                    .map(HttpCookie::getValue).findFirst().orElseThrow();
        }

        void setCookie(String name, String value) {
            HttpCookie cookie = new HttpCookie(name, value);
            cookie.setPath("/");
            cookie.setVersion(0);
            cookies.getCookieStore().add(address("/"), cookie);
        }

        private URI address(String path) {
            return URI.create("http://localhost:" + port + path);
        }

        private Reply exchange(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }
}
