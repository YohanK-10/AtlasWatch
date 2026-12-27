package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.models.Movie;
import com.atlasmind.atlaswatch.repository.MovieGenreRepository;
import com.atlasmind.atlaswatch.repository.MovieKeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieLabel;
import com.atlasmind.atlaswatch.repository.MovieRepository;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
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

    private final ReentrantLock loading = new ReentrantLock();
    private volatile Snapshot snapshot;

    record Film(Movie movie, List<String> genres, Set<SoloMood> moods) {
        double moodMatch(Set<SoloMood> requested) {
            long wanted = requested.stream().filter(mood -> mood != SoloMood.ANY).count();
            return wanted == 0 ? 0.0 : (double) requested.stream().filter(moods::contains).count() / wanted;
        }
    }

    private record Snapshot(List<Film> films, long loadedAtNanos) {
        boolean isFresh() {
            return System.nanoTime() - loadedAtNanos < MAX_AGE.toNanos();
        }
    }

    /**
     * Only one request at a time reads the database. The others use the previous copy, or
     * wait for the first one if there is none yet.
     */
    List<Film> films() {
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

    /** The next request reads the catalog again. */
    void refreshSoon() {
        Snapshot current = snapshot;
        if (current != null) {
            snapshot = new Snapshot(current.films(), System.nanoTime() - MAX_AGE.toNanos());
        }
    }

    private List<Film> load() {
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
            return new Film(movie, filmGenres, moods);
        }).toList();
    }

    private static Map<Long, List<String>> namesByMovieId(List<MovieLabel> labels) {
        return labels.stream().collect(Collectors.groupingBy(
                MovieLabel::movieId, Collectors.mapping(MovieLabel::name, Collectors.toList())));
    }
}
