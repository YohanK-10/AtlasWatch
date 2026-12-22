package com.atlasmind.atlaswatch.service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public enum SoloMood {
    ANY("any", Set.of(), true, Set.of(), Set.of()),
    COMFORTING("comforting", Set.of("comedy", "family", "romance", "animation"), false,
            Set.of("heartwarming", "feel good", "found family", "friendship"),
            Set.of("healing", "community", "gentle")),
    FUNNY("funny", Set.of("comedy", "animation"), true,
            Set.of("parody", "screwball comedy", "absurdist humor", "stand up comedy"),
            Set.of()),
    TENSE("tense", Set.of("thriller", "mystery", "crime", "action"), true,
            Set.of("suspense", "race against time", "hostage", "manhunt", "high stakes", "conspiracy"),
            Set.of("survival", "survival horror", "survival thriller", "struggle for survival", "fight for survival")),
    DARK("dark", Set.of("thriller", "horror", "crime"), false,
            Set.of("murder", "serial killer", "gore", "revenge", "corruption", "bleak", "dystopia", "psychological trauma"),
            Set.of("grim")),
    EMOTIONAL("emotional", Set.of("drama", "romance"), false,
            Set.of("grief", "loss of loved one", "loss of child", "loss of father", "loss of mother", "love and loss",
                    "overcoming loss", "family relationships", "terminal illness", "tearjerker", "self sacrifice",
                    "parental sacrifice"),
            Set.of("loss", "redemption", "reunion", "father son reunion", "mother daughter reunion")),
    THOUGHTFUL("thoughtful", Set.of("science fiction", "history", "documentary"), false,
            Set.of("philosophy", "existential crisis", "social commentary", "ethics", "moral dilemma",
                    "political drama", "political repression", "political dissident"),
            Set.of("existential", "identity", "identity crisis", "cultural identity", "memory")),
    ADVENTUROUS("adventurous", Set.of("adventure", "fantasy", "action", "science fiction"), true,
            Set.of("treasure hunt", "survival adventure", "space exploration"),
            Set.of("quest", "expedition", "journey", "hero s journey", "exploration")),
    COZY("cozy", Set.of("family", "romance", "comedy", "animation"), false,
            Set.of("small town", "friendship", "baking", "feel good", "slice of life"),
            Set.of("community", "holiday", "christmas", "christmas eve")),
    ROMANTIC("romantic", Set.of("romance"), true,
            Set.of("falling in love", "love story", "romantic relationship", "first love"),
            Set.of()),
    EERIE("eerie", Set.of("horror", "mystery"), false,
            Set.of("haunted", "uncanny", "occult", "curse", "mysterious disappearance"),
            Set.of("supernatural", "supernatural horror", "supernatural thriller", "supernatural power", "ghost",
                    "ghost child", "survival horror")),
    HOPEFUL("hopeful", Set.of("family", "adventure", "drama", "animation"), false,
            Set.of("hope and inspiration", "message of hope", "offers hope", "second chance", "overcoming adversity",
                    "follow your dreams", "accomplish their dreams", "dreams of becoming", "big dreams"),
            Set.of("hope", "redemption", "self redemption", "healing", "new beginning", "hopeful")),
    BITTERSWEET("bittersweet", Set.of("drama", "romance", "music"), false,
            Set.of("grief", "nostalgia", "loss of loved one", "loss of child", "loss of father", "loss of mother",
                    "love and loss", "overcoming loss", "coming of age", "farewell", "self sacrifice",
                    "parental sacrifice"),
            Set.of("loss", "reunion", "father son reunion", "mother daughter reunion")),
    MIND_BENDING("mind bending", Set.of("science fiction", "mystery"), false,
            Set.of("time travel", "time loop", "alternate reality", "simulation", "parallel universe", "dream world",
                    "lucid dream", "unreliable narrator", "nonlinear"),
            Set.of()),
    INSPIRING("inspiring", Set.of("history", "drama", "music", "adventure"), false,
            Set.of("overcoming adversity", "underdog", "achievement", "civil rights", "perseverance", "inspirational"),
            Set.of());

    private static final Map<String, SoloMood> LOOKUP = new HashMap<>();
    private static final Pattern NON_WORD_CHARACTERS = Pattern.compile("[^\\p{L}\\p{N}]+");

    static {
        for (SoloMood mood : values()) {
            LOOKUP.put(mood.label, mood);
        }
    }

    private final String label;
    private final Set<String> preferredGenres;
    private final boolean genreOnlyCoverage;
    /** Clear enough to count inside a longer keyword or in the plot summary. */
    private final Set<String> semanticCues;
    /**
     * Words that mean something else in a longer phrase ("memory loss",
     * "secret identity"), so a TMDB keyword must equal one of these exactly.
     */
    private final Set<String> exactKeywordCues;

    SoloMood(
            String label,
            Set<String> preferredGenres,
            boolean genreOnlyCoverage,
            Set<String> semanticCues,
            Set<String> exactKeywordCues
    ) {
        this.label = label;
        this.preferredGenres = preferredGenres;
        this.genreOnlyCoverage = genreOnlyCoverage;
        this.semanticCues = semanticCues;
        this.exactKeywordCues = exactKeywordCues;
    }

    public String displayLabel() {
        return label.substring(0, 1).toUpperCase(Locale.ROOT) + label.substring(1);
    }

    public Set<String> preferredGenres() {
        return preferredGenres;
    }

    boolean isCovered(List<String> genres, List<String> keywords, String overview) {
        if (this == ANY || !allowsGenres(genres)) {
            return false;
        }
        if (hasSemanticEvidence(keywords, overview)) {
            return true;
        }
        if (!genreOnlyCoverage || genres == null) {
            return false;
        }
        return genres.stream()
                .map(SoloMood::normalizeEvidence)
                .anyMatch(preferredGenres::contains);
    }

    /**
     * A cue alone can point the wrong way: "friendship" is a keyword of
     * American History X, and "murder" of Sister Act. These rules drop films
     * whose genres contradict the mood.
     */
    private boolean allowsGenres(List<String> genres) {
        Set<String> names = genres == null
                ? Set.of()
                : genres.stream().map(SoloMood::normalizeEvidence).collect(Collectors.toSet());
        return switch (this) {
            case COMFORTING, COZY -> hasAny(names, "comedy", "family", "romance", "animation")
                    && !hasAny(names, "horror", "thriller", "war", "crime");
            // Animation is a technique: Grave of the Fireflies is animated too.
            case FUNNY -> !names.contains("animation") || hasAny(names, "comedy", "family");
            case TENSE -> !names.contains("family");
            case DARK -> !names.contains("family")
                    && (!names.contains("comedy") || hasAny(names, "horror", "thriller"));
            case EMOTIONAL -> hasAny(names, "drama", "romance", "family", "animation");
            case BITTERSWEET -> names.contains("drama");
            case EERIE -> hasAny(names, "horror", "mystery");
            case HOPEFUL -> hasAny(names, "family", "adventure", "drama", "animation") && !names.contains("horror");
            case MIND_BENDING -> hasAny(names, "science fiction", "mystery", "fantasy", "animation");
            case INSPIRING -> !hasAny(names, "horror", "crime");
            default -> true;
        };
    }

    private static boolean hasAny(Set<String> names, String... wanted) {
        return Arrays.stream(wanted).anyMatch(names::contains);
    }

    List<String> matchingSemanticCues(List<String> keywords, String overview) {
        String normalizedOverview = normalizeEvidence(overview);
        List<String> normalizedKeywords = keywords == null
                ? List.of()
                : keywords.stream().map(SoloMood::normalizeEvidence).filter(value -> !value.isBlank()).toList();

        return Stream.concat(
                        semanticCues.stream().filter(cue -> containsPhrase(normalizedOverview, cue)
                                || normalizedKeywords.stream().anyMatch(keyword -> containsPhrase(keyword, cue))),
                        exactKeywordCues.stream().filter(normalizedKeywords::contains))
                .distinct()
                .sorted()
                .toList();
    }

    boolean hasKeywordEvidence(List<String> keywords) {
        if (keywords == null || keywords.isEmpty()) {
            return false;
        }
        return keywords.stream()
                .map(SoloMood::normalizeEvidence)
                .anyMatch(keyword -> exactKeywordCues.contains(keyword)
                        || semanticCues.stream().anyMatch(cue -> containsPhrase(keyword, cue)));
    }

    boolean hasOverviewEvidence(String overview) {
        String normalizedOverview = normalizeEvidence(overview);
        return semanticCues.stream().anyMatch(cue -> containsPhrase(normalizedOverview, cue));
    }

    boolean hasGenreEvidence(List<String> genres) {
        return genreOnlyCoverage && genres != null && genres.stream()
                .map(SoloMood::normalizeEvidence)
                .anyMatch(preferredGenres::contains);
    }

    private boolean hasSemanticEvidence(List<String> keywords, String overview) {
        // Runs for every film in the catalog on each mood request, so it
        // normalizes the text once and stops at the first cue found.
        StringBuilder text = new StringBuilder(" ").append(normalizeEvidence(overview)).append(' ');
        for (String keyword : keywords == null ? List.<String>of() : keywords) {
            String normalizedKeyword = normalizeEvidence(keyword);
            if (exactKeywordCues.contains(normalizedKeyword)) {
                return true;
            }
            text.append("| ").append(normalizedKeyword).append(' ');
        }
        String evidence = text.toString();
        return semanticCues.stream().anyMatch(cue -> evidence.contains(" " + cue + " "));
    }

    private static boolean containsPhrase(String value, String phrase) {
        if (value == null || value.isBlank() || phrase == null || phrase.isBlank()) {
            return false;
        }
        return (" " + value + " ").contains(" " + phrase + " ");
    }

    private static String normalizeEvidence(String value) {
        if (value == null) {
            return "";
        }
        return NON_WORD_CHARACTERS.matcher(value.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    public static Set<SoloMood> from(List<String> values, String fallbackValue) {
        List<String> rawValues = values == null || values.isEmpty()
                ? (fallbackValue == null || fallbackValue.isBlank() ? List.of("any") : List.of(fallbackValue))
                : values;

        Set<SoloMood> resolved = rawValues.stream()
                .map(SoloMood::fromSingle)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (resolved.isEmpty()) {
            return Set.of(ANY);
        }

        if (resolved.size() > 1) {
            resolved.remove(ANY);
        }

        return resolved.isEmpty() ? Set.of(ANY) : resolved;
    }

    private static SoloMood fromSingle(String value) {
        if (value == null || value.isBlank()) {
            return ANY;
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ');
        SoloMood mood = LOOKUP.get(normalized);
        if (mood == null) {
            throw new IllegalArgumentException("Invalid mood: '" + value + "'.");
        }
        return mood;
    }
}
