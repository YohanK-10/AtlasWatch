package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.config.RecommendationScoringProperties;
import com.atlasmind.atlaswatch.models.Movie;
import com.atlasmind.atlaswatch.repository.MovieGenreRepository;
import com.atlasmind.atlaswatch.repository.MovieKeywordRepository;
import com.atlasmind.atlaswatch.repository.MovieRepository;
import com.atlasmind.atlaswatch.support.TestFixtures;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CandidateRetrieverTest {

    @Test
    void collaborativeScoresAddAnAuthenticatedCandidateChannel() {
        Movie collaborativeMovie = TestFixtures.movie(40L, 400, "Behavioral match");
        CandidateRetriever retriever = retrieverFor(List.of(collaborativeMovie));
        RecommendationContext context = new RecommendationContext(
                1L, Map.of(), Set.of(), Set.of(), Set.of(), Set.of(), UserTasteProfile.empty(), List.of(),
                Map.of(400, 1.0), "stable", false, true);

        List<CatalogCandidate> candidates = retriever.retrieveCandidates(context, Set.of(SoloMood.ANY), 5);

        assertTrue(candidates.stream().anyMatch(candidate -> candidate.movie().getTmdbId().equals(400)
                && candidate.sourceChannels().contains("collaborative")));
    }

    @Test
    void differentRefreshTokensProduceDifferentCandidateSamples() {
        List<Movie> popularCandidates = IntStream.rangeClosed(1, 60)
                .mapToObj(index -> {
                    Movie movie = TestFixtures.movie((long) index, 5000 + index, "Popular " + index);
                    movie.setPopularity(50.0 + index);
                    return movie;
                })
                .toList();

        CandidateRetriever candidateRetriever = retrieverFor(popularCandidates);

        RecommendationContext firstContext = RecommendationContext.createColdStart(
                UserTasteProfile.empty(),
                List.of(),
                Set.of(),
                "refresh-a"
        );
        RecommendationContext secondContext = RecommendationContext.createColdStart(
                UserTasteProfile.empty(),
                List.of(),
                Set.of(),
                "refresh-b"
        );

        List<Integer> firstIds = candidateRetriever.retrieveCandidates(firstContext, java.util.Set.of(SoloMood.ANY), 5)
                .stream()
                .map(candidate -> candidate.movie().getTmdbId())
                .toList();
        List<Integer> secondIds = candidateRetriever.retrieveCandidates(secondContext, java.util.Set.of(SoloMood.ANY), 5)
                .stream()
                .map(candidate -> candidate.movie().getTmdbId())
                .toList();

        assertNotEquals(firstIds, secondIds);
    }

    private static CandidateRetriever retrieverFor(List<Movie> films) {
        MovieRepository movieRepository = mock(MovieRepository.class);
        when(movieRepository.findRecommendationReadyMovies(anyDouble())).thenReturn(films);
        RecommendationScorer scorer = new RecommendationScorer(new RecommendationScoringProperties());
        ContentSimilarityService contentSimilarity = new ContentSimilarityService();
        return new CandidateRetriever(
                new RecommendationCatalog(movieRepository, mock(MovieGenreRepository.class),
                        mock(MovieKeywordRepository.class), scorer, contentSimilarity),
                scorer, contentSimilarity);
    }
}
