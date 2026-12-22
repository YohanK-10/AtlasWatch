package com.atlasmind.atlaswatch.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Named films from the frozen catalog that the mood keywords once got clearly
 * wrong, and films they must keep finding. A matched keyword is not evidence
 * that people feel the mood; these only guard against known mistakes.
 */
class SoloMoodCatalogTest {

    private static final Map<String, EvaluationCatalogDataset.MovieEntry> FILMS = new HashMap<>();

    @BeforeAll
    static void loadCatalog() throws Exception {
        EvaluationCatalogDataset.read(new ObjectMapper(), EvaluationCatalogDataset.RESOURCE_PATH)
                .movies().forEach(film -> FILMS.put(film.title(), film));
    }

    @ParameterizedTest(name = "{1} is not {0} ({2})")
    @CsvSource(delimiter = '|', textBlock = """
            EMOTIONAL    | The Hangover               | memory loss
            EMOTIONAL    | American Pie               | loss of virginity
            EMOTIONAL    | Saccharine                 | weight loss
            EMOTIONAL    | Pulp Fiction               | redemption in a crime comedy
            BITTERSWEET  | The Hangover               | memory loss
            BITTERSWEET  | American Pie               | coming of age in a sex comedy
            COMFORTING   | American History X         | interracial friendship
            COMFORTING   | Midsommar                  | isolated community
            COMFORTING   | Jaws                       | seaside community
            COZY         | Scream                     | small town
            COZY         | The Conjuring 2            | christmas
            FUNNY        | Grave of the Fireflies     | animation
            FUNNY        | Perfect Blue               | animation
            FUNNY        | American Psycho            | satire
            TENSE        | The Devil Wears Prada 2    | survival of a magazine
            DARK         | Sister Act                 | witness to murder
            DARK         | WALL·E                     | dystopia
            THOUGHTFUL   | The Hangover               | memory loss
            THOUGHTFUL   | Spider-Man: Homecoming     | secret identity
            ADVENTUROUS  | The Boy in the Striped Pyjamas | journey inside the camp
            ROMANTIC     | The Conjuring: Last Rites  | wedding
            EERIE        | Frozen                     | curse
            EERIE        | The Usual Suspects         | almost supernatural
            HOPEFUL      | Come and See               | between despair and hope
            HOPEFUL      | Taxi Driver                | dreams of cleaning up
            MIND_BENDING | Coyote Ugly                | pursue her dream
            MIND_BENDING | The Irishman               | nonlinear timeline
            INSPIRING    | GoodFellas                 | based on true story
            INSPIRING    | The Conjuring              | based on true story
            """)
    void clearlyWrongMatchesStayOut(SoloMood mood, String title, String misleadingWord) {
        assertFalse(matches(mood, title), title + " matched " + mood + " again through: " + misleadingWord);
    }

    @ParameterizedTest(name = "{1} is still {0}")
    @CsvSource(delimiter = '|', textBlock = """
            EMOTIONAL    | Hamnet
            EMOTIONAL    | The Lion King
            EMOTIONAL    | The Shawshank Redemption
            BITTERSWEET  | Cinema Paradiso
            COMFORTING   | Toy Story
            COZY         | Klaus
            FUNNY        | The Hangover
            FUNNY        | Finding Nemo
            TENSE        | Apollo 13
            DARK         | Se7en
            THOUGHTFUL   | Oppenheimer
            ADVENTUROUS  | Star Wars
            ROMANTIC     | Titanic
            EERIE        | The Shining
            HOPEFUL      | The Shawshank Redemption
            MIND_BENDING | Inception
            INSPIRING    | The Imitation Game
            """)
    void correctMatchesAreKept(SoloMood mood, String title) {
        assertTrue(matches(mood, title), title + " no longer matches " + mood);
    }

    @Test
    void reasonsNeverQuoteAWordThatDidNotCount() {
        assertEquals(List.of(), SoloMood.EMOTIONAL.matchingSemanticCues(List.of("memory loss"), "A weight loss plan."));
        assertEquals(List.of("loss"), SoloMood.EMOTIONAL.matchingSemanticCues(List.of("loss"), null));
    }

    private boolean matches(SoloMood mood, String title) {
        EvaluationCatalogDataset.MovieEntry film = FILMS.get(title);
        assertNotNull(film, title + " is not in the frozen catalog");
        return mood.isCovered(names(film.genres()), names(film.keywords()), film.overview());
    }

    private static List<String> names(List<EvaluationCatalogDataset.Signal> signals) {
        return signals.stream().map(EvaluationCatalogDataset.Signal::name).toList();
    }
}
