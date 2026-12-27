package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.config.RecommendationScoringProperties;
import com.atlasmind.atlaswatch.dto.request.RecommendationRequestDto;
import com.atlasmind.atlaswatch.dto.response.RecommendationResponseDto;
import com.atlasmind.atlaswatch.models.*;
import com.atlasmind.atlaswatch.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Pageable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Checks what a person sees on Pick for Me, using the real 793-film evaluation
 * catalog. The repositories are in-memory stand-ins that repeat the queries'
 * filters, ordering, exclusions, and page sizes, so no database is needed.
 *
 * These are promises about the lists (no empty results, answers respected, seen
 * films left out). They say nothing about whether people like the picks.
 */
class PickForMeCatalogBehaviourTest {

    private static final int LIMIT = 5;
    private static final List<String> ROTATIONS = List.of("mix-a", "mix-b", "mix-c");
    private static final RecommendationEvaluationPersona VISITOR =
            new RecommendationEvaluationPersona("visitor", false, List.of(), List.of());

    private static final List<Movie> MOVIES = new ArrayList<>();
    private static final Map<Long, List<MovieGenre>> GENRES = new HashMap<>();
    private static final Map<Long, List<MovieKeyword>> KEYWORDS = new HashMap<>();
    private static final Comparator<Movie> BY_POPULARITY = Comparator
            .comparing(Movie::getPopularity, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Movie::getMovieRating, Comparator.reverseOrder());

    private static CollaborativeSimilarityService collaborativeSimilarityService;
    private static MovieRepository movieRepository;
    private static MovieGenreRepository movieGenreRepository;
    private static MovieKeywordRepository movieKeywordRepository;

    private final List<Review> reviews = new ArrayList<>();
    private RecommendationService recommendationService;

    @BeforeAll
    static void loadCatalog() throws Exception {
        long[] nextId = {0};
        movieRepository = stub(MovieRepository.class);
        movieGenreRepository = stub(MovieGenreRepository.class);
        movieKeywordRepository = stub(MovieKeywordRepository.class);
        GenreRepository genreRepository = stub(GenreRepository.class);
        KeywordRepository keywordRepository = stub(KeywordRepository.class);

        when(movieRepository.save(any())).thenAnswer(call -> {
            Movie movie = call.getArgument(0);
            movie.setId(++nextId[0]);
            MOVIES.add(movie);
            return movie;
        });
        when(genreRepository.save(any())).thenAnswer(call -> {
            Genre genre = call.getArgument(0);
            genre.setId(++nextId[0]);
            return genre;
        });
        when(keywordRepository.save(any())).thenAnswer(call -> {
            Keyword keyword = call.getArgument(0);
            keyword.setId(++nextId[0]);
            return keyword;
        });
        when(movieGenreRepository.saveAll(any())).thenAnswer(call -> {
            Iterable<MovieGenre> links = call.getArgument(0);
            links.forEach(link -> GENRES.computeIfAbsent(link.getMovie().getId(), id -> new ArrayList<>()).add(link));
            return List.of();
        });
        when(movieKeywordRepository.saveAll(any())).thenAnswer(call -> {
            Iterable<MovieKeyword> links = call.getArgument(0);
            links.forEach(link -> KEYWORDS.computeIfAbsent(link.getMovie().getId(), id -> new ArrayList<>()).add(link));
            return List.of();
        });

        ObjectMapper objectMapper = new ObjectMapper();
        EvaluationCatalogDataset.seed(
                EvaluationCatalogDataset.read(objectMapper, EvaluationCatalogDataset.RESOURCE_PATH),
                movieRepository, genreRepository, keywordRepository, movieGenreRepository, movieKeywordRepository
        );
        stubQueries();

        collaborativeSimilarityService = new CollaborativeSimilarityService(
                objectMapper, new ClassPathResource("models/movielens-latent-factors.json.gz"), true
        );
        collaborativeSimilarityService.loadModel();
    }

    @BeforeEach
    void createService() {
        recommendationService = serviceUsing(collaborativeSimilarityService);
    }

    private RecommendationService serviceUsing(CollaborativeSimilarityService ratingsModel) {
        RecommendationScoringProperties properties = new RecommendationScoringProperties();
        RecommendationScorer scorer = new RecommendationScorer(properties);
        ReviewRepository reviewRepository = stub(ReviewRepository.class);
        when(reviewRepository.findByUserIdWithDetails(any())).thenAnswer(call -> List.copyOf(reviews));

        return new RecommendationService(
                stub(WatchlistRepository.class),
                reviewRepository,
                movieGenreRepository,
                movieKeywordRepository,
                movieRepository,
                stub(RecommendationImpressionRepository.class),
                stub(CatalogIngestionService.class),
                new UserTasteProfileService(),
                scorer,
                new RecommendationReasonBuilder(properties),
                new CandidateRetriever(
                        movieGenreRepository, movieKeywordRepository, movieRepository, scorer,
                        new ContentSimilarityService()
                ),
                new RecommendationCatalog(movieRepository, movieGenreRepository, movieKeywordRepository),
                ratingsModel,
                new NoOpCacheManager(),
                new SimpleMeterRegistry()
        );
    }

    @Test
    void savedPromptsAreFilledWheneverTheCatalogHasEnoughMatchingFilms() throws Exception {
        for (String line : Files.readAllLines(Path.of("docs/evaluation/session-intent-prompts-v1.csv")).stream().skip(1).toList()) {
            String[] prompt = line.split(",", -1);
            List<String> moods = new ArrayList<>(List.of(prompt[2]));
            if (!prompt[3].isBlank()) {
                moods.addAll(List.of(prompt[3].split("\\|")));
            }
            long matching = countMatching(moods, prompt[4], prompt[5]);
            for (String rotation : ROTATIONS) {
                List<RecommendationEvaluationRun.Item> picks = pick(moods, prompt[4], prompt[5], rotation);
                assertEquals(Math.min(LIMIT, matching), picks.size(), prompt[1] + " with " + rotation);
                assertTrue(picks.stream().allMatch(RecommendationEvaluationRun.Item::eraSatisfied), prompt[1]);
            }
        }
    }

    @Test
    void anyDecadeCanFillTheList() {
        for (String era : List.of("1980s", "1990s", "2000s", "2010s", "2020s")) {
            for (String rotation : ROTATIONS) {
                List<RecommendationEvaluationRun.Item> picks = pick(List.of("any"), "any", era, rotation);
                assertEquals(LIMIT, picks.size(), era);
                assertTrue(picks.stream().allMatch(RecommendationEvaluationRun.Item::eraSatisfied), era);
            }
        }
    }

    @Test
    void filmsMatchingEveryMoodAreNeverLostWhenThereAreTooFewToFillTheList() {
        int checked = 0;
        List<SoloMood> moods = Arrays.stream(SoloMood.values()).filter(mood -> mood != SoloMood.ANY).toList();
        for (int i = 0; i + 2 < moods.size(); i++) {
            Set<SoloMood> requested = new LinkedHashSet<>(moods.subList(i, i + 3));
            Set<Long> complete = new HashSet<>();
            usableMovies().filter(movie -> moodCoverage(movie, requested) == 3).forEach(movie -> complete.add(movie.getId()));
            if (complete.isEmpty() || complete.size() >= LIMIT) {
                continue;
            }
            checked++;
            for (String rotation : ROTATIONS) {
                List<Long> picked = pick(requested.stream().map(this::requestName).toList(), "any", "any", rotation)
                        .stream().map(RecommendationEvaluationRun.Item::movieId).toList();
                assertTrue(picked.containsAll(complete), requested + " with " + rotation);
            }
        }
        assertTrue(checked > 0, "The catalog should contain at least one such request");
    }

    @Test
    void everySingleMoodIsAnsweredWithMatchingFilms() {
        for (SoloMood mood : SoloMood.values()) {
            if (mood == SoloMood.ANY) {
                continue;
            }
            long matching = usableMovies().filter(movie -> moodCoverage(movie, Set.of(mood)) == 1).count();
            for (String rotation : ROTATIONS) {
                List<RecommendationEvaluationRun.Item> picks = pick(List.of(requestName(mood)), "any", "any", rotation);
                assertEquals(LIMIT, picks.size(), mood.name());
                assertEquals(Math.min(LIMIT, matching),
                        picks.stream().filter(item -> item.moodCoverage() == 1.0).count(), mood.name());
            }
        }
    }

    @Test
    void narrowRequestsAreLeftShortRatherThanFilledWithFilmsThatMissTheMood() {
        int shortLists = 0;
        for (SoloMood mood : SoloMood.values()) {
            if (mood == SoloMood.ANY) {
                continue;
            }
            for (String era : List.of("pre-1980", "1980s", "2010s")) {
                for (String runtime : List.of("short", "long")) {
                    String name = mood + ", " + era + ", " + runtime;
                    long matching = countMatching(List.of(requestName(mood)), runtime, era);
                    List<RecommendationEvaluationRun.Item> picks = pick(List.of(requestName(mood)), runtime, era, "mix-a");
                    assertEquals(Math.min(LIMIT, matching), picks.size(), name);
                    assertTrue(picks.stream().allMatch(item -> item.moodCoverage() == 1.0), name);
                    shortLists += matching < LIMIT ? 1 : 0;
                }
            }
        }
        assertTrue(shortLists > 0, "The catalog should contain at least one such request");
    }

    @Test
    void freshVisitsStartWithDifferentFilmsForEveryMood() {
        for (SoloMood mood : SoloMood.values()) {
            Set<Set<Long>> lists = new HashSet<>();
            Set<Long> films = new HashSet<>();
            for (int visit = 0; visit < 8; visit++) {
                List<Long> picks = ids(pick(List.of(requestName(mood)), "any", "any", "visit-" + visit));
                lists.add(Set.copyOf(picks));
                films.addAll(picks);
            }
            assertTrue(lists.size() >= 6, mood + " gave only " + lists.size() + " different lists in 8 visits");
            assertTrue(films.size() >= 2 * LIMIT, mood + " showed only " + films.size() + " films in 8 visits");
        }
    }

    /** The page loads an "any" list before a mood is picked, so the mood request already carries seen films. */
    @Test
    void visitsDifferWhenTheMoodIsPickedAfterTheOpeningList() {
        for (SoloMood mood : SoloMood.values()) {
            if (mood == SoloMood.ANY) {
                continue;
            }
            Set<Set<Integer>> lists = new HashSet<>();
            Set<Integer> films = new HashSet<>();
            for (int visit = 0; visit < 8; visit++) {
                String token = "visit-" + visit;
                List<Integer> opening = pick(List.of("any"), "any", "any", token).stream()
                        .map(RecommendationEvaluationRun.Item::tmdbId).toList();
                RecommendationRequestDto request = request(List.of(requestName(mood)), "any", "any", token);
                request.setSeenTmdbIds(opening);
                List<Integer> picks = recommendationService.evaluateRecommendations(request, VISITOR).items().stream()
                        .map(RecommendationEvaluationRun.Item::tmdbId).toList();
                lists.add(Set.copyOf(picks));
                films.addAll(picks);
            }
            assertTrue(lists.size() >= 6, mood + " gave only " + lists.size() + " different lists in 8 visits");
            assertTrue(films.size() >= 2 * LIMIT, mood + " showed only " + films.size() + " films in 8 visits");
        }
    }

    @Test
    void tryingAnotherMixKeepsFindingNewFilms() {
        for (List<String> moods : List.of(
                List.of("comforting"),
                List.of("tense", "dark", "eerie"),
                List.of("romantic", "bittersweet", "emotional"))) {
            Set<Integer> seen = new LinkedHashSet<>();
            for (int mix = 1; mix <= 5; mix++) {
                RecommendationRequestDto request = request(moods, "any", "any", "mix-" + mix);
                request.setSeenTmdbIds(List.copyOf(seen));
                recommendationService.evaluateRecommendations(request, VISITOR).items()
                        .forEach(item -> seen.add(item.tmdbId()));
                assertEquals(mix * LIMIT, seen.size(), moods + " repeated a film in mix " + mix);
            }
        }
    }

    @Test
    void oppositeMoodsDoNotShareAList() {
        for (String rotation : ROTATIONS) {
            Set<Long> comforting = new HashSet<>(ids(pick(List.of("comforting"), "any", "any", rotation)));
            comforting.retainAll(ids(pick(List.of("dark"), "any", "any", rotation)));
            assertTrue(comforting.size() <= 1, "Changing comforting to dark kept " + comforting.size() + " films");
        }
    }

    @Test
    void eachMainSourceOffersAtLeastThreeTimesTheFilmsTheListShows() {
        for (String rotation : ROTATIONS) {
            Map<String, RecommendationEvaluationRun.ChannelStats> sources = recommendationService
                    .evaluateRecommendations(request(List.of("any"), "any", "any", rotation), VISITOR).channelStats();
            for (String source : List.of("popular", "high-rated")) {
                int offered = sources.get(source).uniqueAdded();
                assertTrue(offered >= 3 * LIMIT, source + " offered only " + offered + " films to choose from");
            }
        }
    }

    /**
     * Proves the trained ratings model is connected, not that it improves the picks.
     * It uses dramas because the model knows few recent films, and someone who has
     * rated only films it doesn't know gets no influence from it.
     */
    @Test
    void theTrainedRatingsModelInfluencesTheListOfSomeoneWithRatings() throws Exception {
        User user = new User("viewer", "viewer@example.com", "unused");
        user.setId(1L);
        reviewPopularFilms(user, 10, inGenres(List.of("drama")));
        CollaborativeSimilarityService disabled = new CollaborativeSimilarityService(
                new ObjectMapper(), new ClassPathResource("models/movielens-latent-factors.json.gz"), false);
        disabled.loadModel();
        RecommendationService withoutModel = serviceUsing(disabled);

        long changed = Arrays.stream(SoloMood.values()).filter(mood -> {
            RecommendationRequestDto request = request(List.of(requestName(mood)), "any", "any", "mix-a");
            return !tmdbIds(recommendationService.getRecommendations(user, request))
                    .equals(tmdbIds(withoutModel.getRecommendations(user, request)));
        }).count();
        assertTrue(changed > 0, "Turning the ratings model off changed nothing for any mood");
    }

    @Test
    void filmsTheUserReviewedAreNeverRecommended() {
        User user = new User("viewer", "viewer@example.com", "unused");
        user.setId(1L);
        Set<Integer> reviewed = reviewPopularFilms(user, 30, movie -> true);

        for (SoloMood mood : SoloMood.values()) {
            List<RecommendationResponseDto> picks = recommendationService.getRecommendations(
                    user, request(List.of(requestName(mood)), "any", "any", "mix-a"));
            assertEquals(LIMIT, picks.size(), mood.name());
            assertTrue(picks.stream().noneMatch(pick -> reviewed.contains(pick.getTmdbId())), mood.name());
        }
    }

    private Set<Integer> reviewPopularFilms(User user, int count, Predicate<Movie> chosen) {
        Set<Integer> reviewed = new HashSet<>();
        usableMovies().filter(chosen).sorted(BY_POPULARITY).limit(count).forEach(movie -> {
            Review review = new Review();
            review.setUser(user);
            review.setMovie(movie);
            review.setRating(9);
            review.setCreatedAt(LocalDateTime.of(2026, 1, 1, 12, 0));
            reviews.add(review);
            reviewed.add(movie.getTmdbId());
        });
        return reviewed;
    }

    private List<Integer> tmdbIds(List<RecommendationResponseDto> picks) {
        return picks.stream().map(RecommendationResponseDto::getTmdbId).toList();
    }

    private List<RecommendationEvaluationRun.Item> pick(List<String> moods, String runtime, String era, String rotation) {
        return recommendationService.evaluateRecommendations(request(moods, runtime, era, rotation), VISITOR).items();
    }

    private RecommendationRequestDto request(List<String> moods, String runtime, String era, String rotation) {
        RecommendationRequestDto request = new RecommendationRequestDto(moods, runtime, LIMIT);
        request.setReleaseEras(List.of(era));
        request.setRefreshToken(rotation);
        return request;
    }

    private List<Long> ids(List<RecommendationEvaluationRun.Item> items) {
        return items.stream().map(RecommendationEvaluationRun.Item::movieId).toList();
    }

    /** Films the rules allow: one that misses the mood never counts. */
    private long countMatching(List<String> moodNames, String runtime, String era) {
        Set<SoloMood> moods = SoloMood.from(moodNames, null);
        RuntimePreference runtimePreference = RuntimePreference.from(runtime);
        Set<ReleaseEra> eras = ReleaseEra.from(List.of(era));
        int required = switch (moods.size()) {
            case 1 -> moods.contains(SoloMood.ANY) ? 0 : 1;
            case 2 -> 1;
            case 3 -> 2;
            default -> (int) Math.ceil(moods.size() * 0.6);
        };
        return usableMovies()
                .filter(movie -> runtimePreference == RuntimePreference.ANY
                        || runtimePreference.passesHardFilter(movie.getRuntime()))
                .filter(movie -> !ReleaseEra.hasIntent(eras)
                        || eras.stream().anyMatch(candidate -> candidate.matches(movie.getReleaseDate())))
                .filter(movie -> moodCoverage(movie, moods) >= required)
                .count();
    }

    private long moodCoverage(Movie movie, Set<SoloMood> moods) {
        List<String> genres = GENRES.getOrDefault(movie.getId(), List.of()).stream()
                .map(link -> link.getGenre().getName()).toList();
        List<String> keywords = KEYWORDS.getOrDefault(movie.getId(), List.of()).stream()
                .map(link -> link.getKeyword().getName()).toList();
        return moods.stream().filter(mood -> mood.isCovered(genres, keywords, movie.getOverview())).count();
    }

    private String requestName(SoloMood mood) {
        return mood.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static java.util.stream.Stream<Movie> usableMovies() {
        return MOVIES.stream()
                .filter(PickForMeCatalogBehaviourTest::isReady)
                .filter(movie -> movie.getRuntime() >= RecommendationScorer.MIN_RECOMMENDATION_RUNTIME);
    }

    private static boolean isReady(Movie movie) {
        return movie.getMovieRating() != null
                && movie.getMovieRating() >= RecommendationScorer.MIN_RECOMMENDATION_RATING
                && movie.getRuntime() != null
                && movie.getReleaseDate() != null
                && movie.getPosterPath() != null && !movie.getPosterPath().isBlank()
                && movie.getOverview() != null && !movie.getOverview().isBlank();
    }

    private static List<Movie> query(Predicate<Movie> filter, Comparator<Movie> order, Collection<Long> excluded, Pageable page) {
        return MOVIES.stream()
                .filter(PickForMeCatalogBehaviourTest::isReady)
                .filter(filter)
                .filter(movie -> !excluded.contains(movie.getId()))
                .sorted(order)
                .limit(page == null ? Long.MAX_VALUE : page.getPageSize())
                .toList();
    }

    private static Predicate<Movie> inGenres(Collection<String> names) {
        return movie -> GENRES.getOrDefault(movie.getId(), List.of()).stream()
                .anyMatch(link -> names.contains(link.getGenre().getName().toLowerCase(Locale.ROOT)));
    }

    private static Comparator<Movie> byWeightedRating(double priorMean, double priorWeight) {
        return Comparator.comparingDouble((Movie movie) -> {
            double votes = movie.getVoteCount() == null ? 0 : movie.getVoteCount();
            return -(votes * movie.getMovieRating() + priorWeight * priorMean) / (votes + priorWeight);
        }).thenComparing(BY_POPULARITY);
    }

    private static void stubQueries() {
        Predicate<Movie> everything = movie -> true;
        Predicate<Movie> hasPopularity = movie -> movie.getPopularity() != null;
        Comparator<Movie> byId = Comparator.comparing(Movie::getId);

        when(movieRepository.findRecommendationReadyMovies(anyDouble()))
                .thenAnswer(call -> query(everything, byId, Set.of(), null));
        when(movieRepository.findRecommendationReadyMoviesExcluding(anyDouble(), anyCollection()))
                .thenAnswer(call -> query(everything, byId, call.getArgument(1), null));
        when(movieRepository.findRecommendationReadyPopularMovies(anyDouble(), any()))
                .thenAnswer(call -> query(hasPopularity, BY_POPULARITY, Set.of(), call.getArgument(1)));
        when(movieRepository.findRecommendationReadyPopularMoviesExcluding(anyDouble(), anyCollection(), any()))
                .thenAnswer(call -> query(hasPopularity, BY_POPULARITY, call.getArgument(1), call.getArgument(2)));
        when(movieRepository.findRecommendationReadyTopRatedMovies(anyDouble(), anyDouble(), anyDouble(), any()))
                .thenAnswer(call -> query(everything, byWeightedRating(call.getArgument(1), call.getArgument(2)),
                        Set.of(), call.getArgument(3)));
        when(movieRepository.findRecommendationReadyTopRatedMoviesExcluding(
                anyDouble(), anyDouble(), anyDouble(), anyCollection(), any()))
                .thenAnswer(call -> query(everything, byWeightedRating(call.getArgument(1), call.getArgument(2)),
                        call.getArgument(3), call.getArgument(4)));
        when(movieRepository.findByTmdbIdIn(anyCollection())).thenAnswer(call -> {
            Collection<Integer> tmdbIds = call.getArgument(0);
            return MOVIES.stream().filter(movie -> tmdbIds.contains(movie.getTmdbId())).toList();
        });
        when(movieGenreRepository.findDistinctRecommendationReadyMoviesByGenreNames(anyCollection(), anyDouble(), any()))
                .thenAnswer(call -> query(inGenres(call.getArgument(0)), BY_POPULARITY, Set.of(), call.getArgument(2)));
        when(movieGenreRepository.findDistinctRecommendationReadyMoviesByGenreNamesExcluding(
                anyCollection(), anyDouble(), anyCollection(), any()))
                .thenAnswer(call -> query(inGenres(call.getArgument(0)), BY_POPULARITY,
                        call.getArgument(2), call.getArgument(3)));
        when(movieGenreRepository.findByMovieIdInWithGenre(anyCollection()))
                .thenAnswer(call -> linksFor(GENRES, call.getArgument(0)));
        when(movieGenreRepository.findGenreLabels(anyCollection()))
                .thenAnswer(call -> linksFor(GENRES, call.getArgument(0)).stream()
                        .map(link -> new MovieLabel(link.getMovie().getId(), link.getGenre().getName())).toList());
        when(movieKeywordRepository.findKeywordLabels(anyCollection()))
                .thenAnswer(call -> linksFor(KEYWORDS, call.getArgument(0)).stream()
                        .map(link -> new MovieLabel(link.getMovie().getId(), link.getKeyword().getName())).toList());
        when(movieKeywordRepository.findByMovieIdInWithKeyword(anyCollection()))
                .thenAnswer(call -> linksFor(KEYWORDS, call.getArgument(0)));
    }

    private static <T> List<T> linksFor(Map<Long, List<T>> links, Collection<Long> movieIds) {
        return new LinkedHashSet<>(movieIds).stream()
                .flatMap(id -> links.getOrDefault(id, List.of()).stream())
                .toList();
    }

    private static <T> T stub(Class<T> type) {
        return mock(type, withSettings().stubOnly());
    }
}
