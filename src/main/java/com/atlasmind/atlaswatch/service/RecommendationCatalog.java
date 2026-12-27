package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.models.Movie;
import com.atlasmind.atlaswatch.repository.MovieGenreRepository;
import com.atlasmind.atlaswatch.repository.MovieKeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieLabel;
import com.atlasmind.atlaswatch.repository.MovieRepository;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * One shared, read-only copy of every recommendable film with its genres, keywords and moods.
 *
 * Pick for Me checks each request against the whole catalog. Reading it from PostgreSQL every
 * time cost about a second of processor time per list, so a few visitors at once made everyone
 * wait. Nothing personal is kept here. The films are shared between requests: never change them.
 */
@Component
@RequiredArgsConstructor
class RecommendationCatalog {

    /** Films added outside a catalog load, such as by a search, appear after at most this long. */
    static final Duration MAX_AGE = Duration.ofMinutes(5);

    private final MovieRepository movieRepository;
    private final MovieGenreRepository movieGenreRepository;
    private final MovieKeywordRepository movieKeywordRepository;
    private final RecommendationScorer recommendationScorer;
    private final ContentSimilarityService contentSimilarityService;

    private final ReentrantLock loading = new ReentrantLock();
    private volatile Snapshot snapshot;

    record Film(Movie movie, MovieSignalFeatures features, Set<SoloMood> moods, PlotWords plotWords) {
        double moodMatch(Set<SoloMood> requested) {
            long wanted = requested.stream().filter(mood -> mood != SoloMood.ANY).count();
            return wanted == 0 ? 0.0 : (double) requested.stream().filter(moods::contains).count() / wanted;
        }
    }

    /** The same films in the orders the candidate channels need, sorted once per load. */
    record Films(
            List<Film> all,
            List<Film> byPopularity,
            List<Film> byQuality,
            Map<Long, Film> byId,
            PlotWords.Vocabulary vocabulary
    ) {
        List<Movie> mostPopular(Set<Long> excludedIds, int limit) {
            return first(byPopularity, film -> film.movie().getPopularity() != null, excludedIds, limit);
        }

        List<Movie> bestRated(Set<Long> excludedIds, int limit) {
            return first(byQuality, film -> true, excludedIds, limit);
        }

        /** @param genreNames in lower case */
        List<Movie> mostPopularInGenres(Collection<String> genreNames, Set<Long> excludedIds, int limit) {
            return first(byPopularity, film -> film.features().genres().stream()
                    .anyMatch(genre -> genreNames.contains(genre.toLowerCase(Locale.ROOT))), excludedIds, limit);
        }

        List<Movie> except(Set<Long> excludedIds) {
            return first(all, film -> true, excludedIds, Integer.MAX_VALUE);
        }

        private static List<Movie> first(
                List<Film> films, Predicate<Film> wanted, Set<Long> excludedIds, int limit) {
            return films.stream()
                    .filter(film -> !excludedIds.contains(film.movie().getId()))
                    .filter(wanted)
                    .limit(limit)
                    .map(Film::movie)
                    .toList();
        }
    }

    private record Snapshot(Films films, long loadedAtNanos) {
        boolean isFresh() {
            return System.nanoTime() - loadedAtNanos < MAX_AGE.toNanos();
        }
    }

    /**
     * Only one request at a time reads the database. The others use the previous copy, or
     * wait for the first one if there is none yet.
     */
    Films films() {
        Snapshot current = snapshot;
        if (current != null && (current.isFresh() || !loading.tryLock())) {
            return current.films();
        }
        if (current == null) {
            loading.lock();
        }
        try {
            if (snapshot == null || !snapshot.isFresh()) {
                snapshot = new Snapshot(load(), System.nanoTime());
            }
            return snapshot.films();
        } finally {
            loading.unlock();
        }
    }

    /** Genres and keywords by film id. Only films missing from the shared copy are read from the database. */
    Map<Long, MovieSignalFeatures> featuresOf(Collection<Long> movieIds) {
        Map<Long, Film> known = films().byId();
        List<Long> unknownIds = movieIds.stream()
                .filter(id -> id != null && !known.containsKey(id)).distinct().toList();
        Map<Long, List<String>> genres = unknownIds.isEmpty()
                ? Map.of() : namesByMovieId(movieGenreRepository.findGenreLabels(unknownIds));
        Map<Long, List<String>> keywords = unknownIds.isEmpty()
                ? Map.of() : namesByMovieId(movieKeywordRepository.findKeywordLabels(unknownIds));

        Map<Long, MovieSignalFeatures> features = new LinkedHashMap<>();
        for (Long id : movieIds) {
            if (id != null) {
                features.put(id, known.containsKey(id) ? known.get(id).features() : new MovieSignalFeatures(
                        genres.getOrDefault(id, List.of()), keywords.getOrDefault(id, List.of())));
            }
        }
        return features;
    }

    /** The next request reads the catalog again. */
    void refreshSoon() {
        Snapshot current = snapshot;
        if (current != null) {
            snapshot = new Snapshot(current.films(), System.nanoTime() - MAX_AGE.toNanos());
        }
    }

    private Films load() {
        PlotWords.Vocabulary vocabulary = new PlotWords.Vocabulary();
        List<Film> films = readFilms(vocabulary);
        // The database put films without a popularity first, so this does too.
        Comparator<Film> byPopularity = Comparator
                .comparing((Film film) -> film.movie().getPopularity(), Comparator.nullsFirst(Comparator.reverseOrder()))
                .thenComparing(film -> film.movie().getMovieRating(), Comparator.reverseOrder())
                .thenComparing(film -> film.movie().getCachedAt(), Comparator.nullsFirst(Comparator.reverseOrder()));
        Comparator<Film> byQuality = Comparator
                .comparingDouble((Film film) -> recommendationScorer.confidenceAdjustedRating(film.movie())).reversed()
                .thenComparing(film -> film.movie().getPopularity(), Comparator.nullsFirst(Comparator.reverseOrder()))
                .thenComparing(film -> film.movie().getCachedAt(), Comparator.nullsFirst(Comparator.reverseOrder()));
        return new Films(
                films,
                films.stream().sorted(byPopularity).toList(),
                films.stream().sorted(byQuality).toList(),
                films.stream().collect(Collectors.toMap(film -> film.movie().getId(), film -> film)),
                vocabulary
        );
    }

    private List<Film> readFilms(PlotWords.Vocabulary vocabulary) {
        List<Movie> movies = movieRepository.findRecommendationReadyMovies(
                RecommendationScorer.MIN_RECOMMENDATION_RATING);
        if (movies.isEmpty()) {
            return List.of();
        }
        List<Long> movieIds = movies.stream().map(Movie::getId).toList();
        Map<Long, List<String>> genres = namesByMovieId(movieGenreRepository.findGenreLabels(movieIds));
        Map<Long, List<String>> keywords = namesByMovieId(movieKeywordRepository.findKeywordLabels(movieIds));
        return movies.stream().map(movie -> {
            List<String> filmGenres = genres.getOrDefault(movie.getId(), List.of());
            List<String> filmKeywords = keywords.getOrDefault(movie.getId(), List.of());
            Set<SoloMood> moods = Arrays.stream(SoloMood.values())
                    .filter(mood -> mood.isCovered(filmGenres, filmKeywords, movie.getOverview()))
                    .collect(Collectors.toUnmodifiableSet());
            return new Film(movie, new MovieSignalFeatures(filmGenres, filmKeywords), moods,
                    vocabulary.encode(contentSimilarityService.tokenizeContent(movie.getOverview(), filmKeywords)));
        }).toList();
    }

    private static Map<Long, List<String>> namesByMovieId(List<MovieLabel> labels) {
        return labels.stream().collect(Collectors.groupingBy(
                MovieLabel::movieId, Collectors.mapping(MovieLabel::name, Collectors.toList())));
    }
}
