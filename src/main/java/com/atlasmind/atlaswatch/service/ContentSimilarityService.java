package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.models.Movie;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
class ContentSimilarityService {

    private static final Set<String> CONTENT_STOPWORDS = Set.of(
            "about", "after", "all", "also", "and", "are", "because", "before", "been", "being",
            "between", "but", "can", "during", "each", "for", "from", "into", "its", "more",
            "over", "that", "their", "them", "then", "there", "they", "this", "through", "when",
            "where", "which", "while", "with", "your"
    );

    List<PreparedCandidate> rankCandidates(
            List<Movie> seedMovies,
            List<Movie> candidateMovies,
            Map<Long, List<String>> keywordsByMovieId
    ) {
        PlotWords.Vocabulary vocabulary = new PlotWords.Vocabulary();
        return rankCandidates(seedMovies, candidateMovies, vocabulary, movie -> vocabulary.encode(tokenizeContent(
                movie.getOverview(), keywordsByMovieId.getOrDefault(movie.getId(), List.of()))));
    }

    /**
     * Ranks films by how much their words resemble those of the seed films. Rare words count
     * for more than common ones (TF-IDF with cosine similarity).
     *
     * @param wordsOf must use the given vocabulary
     */
    List<PreparedCandidate> rankCandidates(
            List<Movie> seedMovies,
            List<Movie> candidateMovies,
            PlotWords.Vocabulary vocabulary,
            Function<Movie, PlotWords> wordsOf
    ) {
        if (seedMovies == null || seedMovies.isEmpty() || candidateMovies == null || candidateMovies.isEmpty()) {
            return List.of();
        }

        Set<Long> seedMovieIds = seedMovies.stream()
                .map(Movie::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<PlotWords> seeds = seedMovies.stream().map(wordsOf).filter(words -> words.total() > 0).toList();
        if (seeds.isEmpty()) {
            return List.of();
        }
        List<Movie> movies = candidateMovies.stream()
                .filter(movie -> movie != null && movie.getId() != null && !seedMovieIds.contains(movie.getId()))
                .toList();
        List<PlotWords> candidates = movies.stream().map(wordsOf).toList();

        double[] rarity = rarityOfWords(seeds, candidates, vocabulary.size());
        double[] seedProfile = new double[rarity.length];
        for (PlotWords seed : seeds) {
            for (int index = 0; index < seed.ids().length; index++) {
                int word = seed.ids()[index];
                seedProfile[word] += weight(seed, index, rarity) / seeds.size();
            }
        }
        double seedMagnitude = Math.sqrt(Arrays.stream(seedProfile).map(value -> value * value).sum());

        List<PreparedCandidate> ranked = new ArrayList<>();
        for (int position = 0; position < movies.size(); position++) {
            double similarity = cosineSimilarity(candidates.get(position), seedProfile, seedMagnitude, rarity);
            if (similarity >= RecommendationScorer.MIN_CONTENT_SIMILARITY_SCORE) {
                ranked.add(new PreparedCandidate(movies.get(position), similarity));
            }
        }
        ranked.sort(Comparator
                .comparingDouble(PreparedCandidate::contentSimilarityScore).reversed()
                .thenComparing(candidate -> candidate.movie().getMovieRating(), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(candidate -> candidate.movie().getPopularity(), Comparator.nullsLast(Comparator.reverseOrder())));
        return ranked;
    }

    private double[] rarityOfWords(List<PlotWords> seeds, List<PlotWords> candidates, int vocabularySize) {
        int[] filmsWithWord = new int[vocabularySize];
        int films = 0;
        for (List<PlotWords> group : List.of(seeds, candidates)) {
            for (PlotWords words : group) {
                films += words.total() > 0 ? 1 : 0;
                for (int word : words.ids()) {
                    filmsWithWord[word]++;
                }
            }
        }
        double[] rarity = new double[vocabularySize];
        for (int word = 0; word < vocabularySize; word++) {
            rarity[word] = Math.log((double) (films + 1) / (filmsWithWord[word] + 1)) + 1.0;
        }
        return rarity;
    }

    private double weight(PlotWords words, int index, double[] rarity) {
        return (double) words.counts()[index] / words.total() * rarity[words.ids()[index]];
    }

    private double cosineSimilarity(PlotWords words, double[] seedProfile, double seedMagnitude, double[] rarity) {
        double dotProduct = 0.0;
        double squares = 0.0;
        for (int index = 0; index < words.ids().length; index++) {
            double weight = weight(words, index, rarity);
            dotProduct += weight * seedProfile[words.ids()[index]];
            squares += weight * weight;
        }
        if (dotProduct <= 0.0 || seedMagnitude == 0.0) {
            return 0.0;
        }
        return Math.min(1.0, dotProduct / (seedMagnitude * Math.sqrt(squares)));
    }

    List<String> tokenizeContent(String text, List<String> keywords) {
        List<String> tokens = new ArrayList<>();
        if (text != null && !text.isBlank()) {
            tokens.addAll(Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                    .filter(token -> token.length() >= 3)
                    .filter(token -> !CONTENT_STOPWORDS.contains(token))
                    .toList());
        }
        if (keywords != null) {
            for (String keyword : keywords) {
                if (keyword == null || keyword.isBlank()) {
                    continue;
                }
                String normalizedPhrase = keyword.trim().toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9]+", " ")
                        .trim();
                if (normalizedPhrase.isBlank()) {
                    continue;
                }
                String compactPhrase = normalizedPhrase.replace(' ', '_');
                if (compactPhrase.length() >= 3) {
                    tokens.add(compactPhrase);
                }
                tokens.addAll(Arrays.stream(normalizedPhrase.split("\\s+"))
                        .filter(token -> token.length() >= 3)
                        .filter(token -> !CONTENT_STOPWORDS.contains(token))
                        .toList());
            }
        }
        return tokens;
    }
}
