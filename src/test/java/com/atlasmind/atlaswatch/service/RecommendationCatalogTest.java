package com.atlasmind.atlaswatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.atlasmind.atlaswatch.config.RecommendationScoringProperties;
import com.atlasmind.atlaswatch.models.Movie;
import com.atlasmind.atlaswatch.repository.MovieGenreRepository;
import com.atlasmind.atlaswatch.repository.MovieKeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieRepository;
import com.atlasmind.atlaswatch.support.TestFixtures;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RecommendationCatalogTest {

    private final MovieRepository movies = mock(MovieRepository.class);
    private final RecommendationCatalog catalog = new RecommendationCatalog(
            movies, mock(MovieGenreRepository.class), mock(MovieKeywordRepository.class),
            new RecommendationScorer(new RecommendationScoringProperties()), new ContentSimilarityService());
    private final Movie first = TestFixtures.movie(1L, 101, "First");
    private final Movie second = TestFixtures.movie(2L, 102, "Second");

    @Test
    void manyVisitorsAtOnceReadTheDatabaseOnce() throws Exception {
        when(movies.findRecommendationReadyMovies(anyDouble())).thenAnswer(call -> {
            Thread.sleep(100);
            return List.of(first);
        });
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            Callable<Integer> visit = () -> catalog.films().all().size();
            for (Future<Integer> size : pool.invokeAll(Collections.nCopies(20, visit))) {
                assertEquals(1, size.get());
            }
        } finally {
            pool.shutdownNow();
        }
        verify(movies, times(1)).findRecommendationReadyMovies(anyDouble());
    }

    @Test
    void visitorsUseTheOldCopyWhileOneOfThemLoadsTheNewOne() throws Exception {
        CountDownLatch reloading = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        when(movies.findRecommendationReadyMovies(anyDouble())).thenReturn(List.of(first)).thenAnswer(call -> {
            reloading.countDown();
            finish.await(5, TimeUnit.SECONDS);
            return List.of(first, second);
        });
        catalog.films();
        catalog.refreshSoon();

        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> loader = other.submit(() -> catalog.films().all().size());
            reloading.await(5, TimeUnit.SECONDS);
            assertEquals(1, catalog.films().all().size());
            finish.countDown();
            assertEquals(2, loader.get(5, TimeUnit.SECONDS));
            assertEquals(2, catalog.films().all().size());
        } finally {
            finish.countDown();
            other.shutdownNow();
        }
    }
}
