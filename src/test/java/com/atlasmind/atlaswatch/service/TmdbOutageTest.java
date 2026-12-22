package com.atlasmind.atlaswatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.atlasmind.atlaswatch.controller.MovieController;
import com.atlasmind.atlaswatch.dto.tmdb.SearchResponseDto;
import com.atlasmind.atlaswatch.exceptions.ResourceNotFoundException;
import com.atlasmind.atlaswatch.exceptions.ServiceUnavailableException;
import com.atlasmind.atlaswatch.models.Movie;
import com.atlasmind.atlaswatch.repository.GenreRepository;
import com.atlasmind.atlaswatch.repository.KeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieGenreRepository;
import com.atlasmind.atlaswatch.repository.MovieKeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieRepository;
import com.atlasmind.atlaswatch.support.TestFixtures;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

/** TmdbApiService answers null when TMDB does not respond. Pages must still show what we have. */
@SpringJUnitConfig
class TmdbOutageTest {

    @Configuration
    @EnableCaching
    @Import({MovieService.class, MovieController.class})
    static class Config {
        // Refuses null like the Redis cache does.
        @Bean
        CacheManager cacheManager() {
            ConcurrentMapCacheManager manager = new ConcurrentMapCacheManager("trending");
            manager.setAllowNullValues(false);
            return manager;
        }
    }

    @Autowired private MovieController controller;
    @Autowired private CacheManager cacheManager;
    @MockitoBean private MovieRepository movies;
    @MockitoBean private GenreRepository genres;
    @MockitoBean private MovieGenreRepository movieGenres;
    @MockitoBean private KeywordRepository keywords;
    @MockitoBean private MovieKeywordRepository movieKeywords;
    @MockitoBean private TmdbApiService tmdb;

    @BeforeEach
    void emptyCache() {
        cacheManager.getCache("trending").clear();
    }

    @Test
    void homepageShowsSavedFilmsAndRecoversAsSoonAsTmdbDoes() {
        when(movies.findTopPopularMovies(any())).thenReturn(films(2));

        SearchResponseDto duringOutage = controller.getTrendingMovies().getBody();
        assertTrue(duringOutage.isFromSavedFilms());
        assertEquals(2, duringOutage.getResults().size());

        SearchResponseDto live = new SearchResponseDto(1, List.of(), 1, 0);
        when(tmdb.getTrendingMovies()).thenReturn(live);
        assertSame(live, controller.getTrendingMovies().getBody());
        assertFalse(live.isFromSavedFilms());
    }

    @Test
    void searchUsesSavedFilmsAndKnowsWhenThereAreMore() {
        when(movies.searchByFullText("dream", 21, 0)).thenReturn(films(21));
        when(movies.searchByFullText("dream", 21, 20)).thenReturn(films(1));

        SearchResponseDto first = controller.searchMovies("dream", 1).getBody();
        assertTrue(first.isFromSavedFilms());
        assertEquals(20, first.getResults().size());
        assertEquals(2, first.getTotalPages());
        assertEquals(2, controller.searchMovies("dream", 2).getBody().getTotalPages());
    }

    @Test
    void searchDoesNotClaimAFilmIsMissingWhenItCouldNotLook() {
        when(movies.searchByFullText(eq("dream"), anyInt(), anyInt())).thenReturn(List.of());

        assertThrows(ServiceUnavailableException.class, () -> controller.searchMovies("dream", 1));
    }

    @Test
    void filmPageSeparatesMissingFromUnavailableAndKeepsOldCopies() {
        when(movies.findByTmdbId(1)).thenReturn(Optional.empty());
        assertThrows(ServiceUnavailableException.class, () -> controller.getMovieDetails(1));

        when(tmdb.getMovieDetails(2L)).thenThrow(new ResourceNotFoundException("Movie", "tmdbId", "2"));
        assertThrows(ResourceNotFoundException.class, () -> controller.getMovieDetails(2));

        Movie old = films(1).get(0);
        old.setCachedAt(LocalDateTime.now().minusDays(9));
        when(movies.findByTmdbId(2)).thenReturn(Optional.of(old));
        assertEquals("Film 1", controller.getMovieDetails(2).getBody().getMovieTitle());
    }

    private static List<Movie> films(int count) {
        return LongStream.rangeClosed(1, count)
                .mapToObj(id -> TestFixtures.movie(id, (int) id, "Film " + id)).toList();
    }
}
