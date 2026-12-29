package com.cinecircle;

import com.cinecircle.model.TasteMatchViewModels.CategoryComparison;
import com.cinecircle.model.TasteMatchViewModels.Comparison;
import com.cinecircle.model.TasteMatchViewModels.Member;
import com.cinecircle.model.TasteMatchViewModels.MemberMatch;
import com.cinecircle.model.TasteMatchViewModels.RatingRow;
import com.cinecircle.service.TasteMatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plain JUnit 5 tests for Feature F11 (TasteMatchService scoring and ranking rules).
 */
class TasteMatchServiceTest {

    private static final long ME = 1L;
    private static final long FRIEND_ID = 2L;
    private static final Member FRIEND = new Member(FRIEND_ID, "Obdhi");

    private TasteMatchService service;

    @BeforeEach
    void setUp() {
        service = new TasteMatchService(null);
    }

    @Test
    void eightVsEightGivesOneHundred() {
        List<RatingRow> ratings = List.of(
                uniformRating(ME, 10L, "Drama", 8),
                uniformRating(FRIEND_ID, 10L, "Drama", 8)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertEquals(100, comparison.getScore());
        assertEquals(100, comparison.getRatingScore());
        assertEquals(100, comparison.getGenreScore());
        assertEquals(1, comparison.getSharedCount());
        assertTrue(comparison.isLowConfidence());
        assertEquals(1, comparison.getBothLoved().size());
        assertEquals(0, comparison.getDisagreements().size());
    }

    @Test
    void tenVsOneGivesZero() {
        List<RatingRow> ratings = List.of(
                uniformRating(ME, 10L, "Drama", 10),
                uniformRating(FRIEND_ID, 10L, "Drama", 1)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertEquals(0, comparison.getScore());
        assertEquals(0, comparison.getRatingScore());
        assertNull(comparison.getGenreScore());
        assertEquals(1, comparison.getDisagreements().size());
        assertEquals(9.0, comparison.getDisagreements().get(0).getGap(), 0.0001);
    }

    @Test
    void eightVsSixGivesSeventyEightWithNullGenreScore() {
        List<RatingRow> ratings = List.of(
                uniformRating(ME, 10L, "Drama", 8),
                uniformRating(FRIEND_ID, 10L, "Drama", 6)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertEquals(78, comparison.getScore());
        assertEquals(78, comparison.getRatingScore());
        assertNull(comparison.getGenreScore());
    }

    @Test
    void nineVsSevenGivesEightyThreeUsingUnroundedSubscores() {
        List<RatingRow> ratings = List.of(
                uniformRating(ME, 10L, "Drama", 9),
                uniformRating(FRIEND_ID, 10L, "Drama", 7)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertEquals(83, comparison.getScore());
        assertEquals(78, comparison.getRatingScore());
        assertEquals(100, comparison.getGenreScore());
    }

    @Test
    void tenVsSixAppearsInDisagreements() {
        List<RatingRow> ratings = List.of(
                uniformRating(ME, 10L, "Drama", 10),
                uniformRating(FRIEND_ID, 10L, "Drama", 6)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertEquals(1, comparison.getDisagreements().size());
        assertEquals(10L, comparison.getDisagreements().get(0).getMediaId());
        assertEquals(4.0, comparison.getDisagreements().get(0).getGap(), 0.0001);
    }

    @Test
    void noSharedTitlesGivesNullScore() {
        List<RatingRow> ratings = List.of(
                uniformRating(ME, 10L, "Drama", 8),
                uniformRating(FRIEND_ID, 20L, "Drama", 9)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertNull(comparison.getScore());
        assertNull(comparison.getRatingScore());
        assertEquals(100, comparison.getGenreScore());
        assertEquals(0, comparison.getSharedCount());
        assertFalse(comparison.isLowConfidence());
        assertNotNull(comparison.getCategories());
        assertTrue(comparison.getCategories().isEmpty());
        assertTrue(comparison.getBothLoved().isEmpty());
        assertTrue(comparison.getDisagreements().isEmpty());
    }

    @Test
    void categoriesAreOrderedAndSharedGenresRespectTrimCaseAndCap() {
        List<RatingRow> ratings = List.of(
                new RatingRow(ME, 1L, "One", "MOVIE", 2020, null, "Drama, Sci-Fi, , Action, Thriller", 9, 8, 7, 6, 5),
                new RatingRow(FRIEND_ID, 1L, "One", "MOVIE", 2020, null, "drama, sci-fi, action, thriller", 9, 5, 7, 6, 8),
                uniformRating(ME, 2L, "drama, sci-fi, action", 8),
                uniformRating(FRIEND_ID, 2L, "Drama, SCI-FI", 8),
                uniformRating(ME, 3L, "Drama, Sci-Fi", 8),
                uniformRating(FRIEND_ID, 3L, "Drama, Thriller", 8)
        );

        Comparison comparison = service.compare(ME, FRIEND, ratings);

        assertFalse(comparison.isLowConfidence());
        assertEquals(List.of("Story", "Acting", "Visuals", "Music", "Rewatch Value"),
                comparison.getCategories().stream().map(CategoryComparison::getLabel).toList());
        assertEquals(List.of("Drama", "Sci-Fi", "Action"), comparison.getSharedGenres());
    }

    @Test
    void rankMembersSortsByScoreDescNullsLastThenSharedCountThenName() {
        Member alice = new Member(2L, "Alice");
        Member bob = new Member(3L, "Bob");
        Member charlie = new Member(4L, "Charlie");
        Member dave = new Member(5L, "Dave");

        List<RatingRow> ratings = List.of(
                uniformRating(ME, 1L, "Drama", 8),
                uniformRating(ME, 2L, "Drama", 8),
                uniformRating(ME, 3L, "Drama", 8),
                uniformRating(bob.getId(), 1L, "Drama", 8),
                uniformRating(bob.getId(), 2L, "Drama", 8),
                uniformRating(alice.getId(), 1L, "Drama", 8),
                uniformRating(charlie.getId(), 1L, "Drama", 8),
                uniformRating(dave.getId(), 99L, "Comedy", 9)
        );

        List<MemberMatch> ranked = service.rankMembers(ME, List.of(dave, charlie, alice, bob), ratings);

        assertEquals(List.of("Bob", "Alice", "Charlie", "Dave"),
                ranked.stream().map(m -> m.getMember().getName()).toList());
        assertNull(ranked.get(3).getScore());
    }

    private static RatingRow uniformRating(long userId, long mediaId, String genre, int score) {
        return new RatingRow(
                userId,
                mediaId,
                "Title " + mediaId,
                "MOVIE",
                2024,
                null,
                genre,
                score,
                score,
                score,
                score,
                score
        );
    }
}
