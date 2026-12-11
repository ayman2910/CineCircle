package com.cinecircle;

import com.cinecircle.repository.BracketRepository;
import com.cinecircle.repository.BracketRepository.BracketRow;
import com.cinecircle.repository.BracketRepository.FilmRow;
import com.cinecircle.repository.BracketRepository.MatchupRow;
import com.cinecircle.service.BracketService;
import com.cinecircle.service.BracketService.BracketPage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for Feature F19 (showdown brackets).
 *
 * No database is used: the repository is a Mockito mock, so every test only checks
 * a rule that lives in {@link BracketService}.
 */
class BracketServiceTest {

    private static final long BRACKET_ID = 10L;

    // ------------------------------------------------------------- first visit

    @Test
    void firstVisitCreatesTheBracketAndFourRoundOneMatches() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findBracket()).thenReturn(Optional.empty());
        when(repository.findSeedFilms(8)).thenReturn(films(8, 1));
        when(repository.createBracket(anyString())).thenReturn(BRACKET_ID);
        when(repository.findMatchups(BRACKET_ID)).thenReturn(roundOne(4));

        BracketService service = new BracketService(repository);
        BracketPage page = service.getPage();

        assertFalse(page.isEmpty());
        assertFalse(page.isComplete());
        assertEquals("Round 1, Match 1 of 4", page.getCurrent().getLabel());
        verify(repository, times(4)).insertMatchup(eq(BRACKET_ID), eq(1), anyLong(), anyLong());
        // One call to create the bracket only.
        verify(repository, times(1)).createBracket(anyString());
    }

    @Test
    void tooFewFilmsShowsAPlainMessageAndCreatesNothing() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findBracket()).thenReturn(Optional.empty());
        when(repository.findSeedFilms(8)).thenReturn(films(5, 1));

        BracketService service = new BracketService(repository);
        BracketPage page = service.getPage();

        assertTrue(page.isEmpty());
        assertTrue(page.getEmptyMessage().contains("at least 8 films"));
        assertNull(page.getCurrent());
        verify(repository, never()).createBracket(anyString());
        verify(repository, never()).insertMatchup(anyLong(), eq(1), anyLong(), anyLong());
    }

    // ---------------------------------------------------------- current match

    @Test
    void currentMatchIsTheFirstOpenMatchOfTheEarliestRound() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findBracket()).thenReturn(Optional.of(bracket(2, "ACTIVE")));

        MatchupRow decidedOne = matchup(1L, 1, 101L, 102L, 2, 1, 101L);
        MatchupRow openTwo = matchup(2L, 1, 103L, 104L, 1, 1, null);
        MatchupRow openThree = matchup(3L, 2, 101L, 103L, 0, 0, null);
        when(repository.findMatchups(BRACKET_ID))
                .thenReturn(List.of(decidedOne, openTwo, openThree));

        BracketService service = new BracketService(repository);
        BracketPage page = service.getPage();

        assertEquals(2L, page.getCurrent().getId());
        assertEquals("Round 1, Match 2 of 4", page.getCurrent().getLabel());
        assertEquals("Film 103", page.getCurrent().getTitleA());
    }

    @Test
    void voteBarsSplitTheVotesBetweenTheTwoFilms() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findBracket()).thenReturn(Optional.of(bracket(1, "ACTIVE")));
        when(repository.findMatchups(BRACKET_ID))
                .thenReturn(List.of(matchup(1L, 1, 101L, 102L, 2, 1, null)));

        BracketService service = new BracketService(repository);
        BracketPage page = service.getPage();

        assertEquals(67, page.getCurrent().getPercentA());
        assertEquals(33, page.getCurrent().getPercentB());
        assertEquals("2 votes", page.getCurrent().getVotesALabel());
        assertEquals("1 vote", page.getCurrent().getVotesBLabel());
        assertEquals(1, page.getLastResult().getMatchNumber());
        assertFalse(page.getLastResult().isDecided());
    }

    // ------------------------------------------------------------------ votes

    @Test
    void oneVoteAddsOneAndDoesNotCloseTheMatch() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findMatchup(5L)).thenReturn(Optional.of(matchup(5L, 1, 101L, 102L, 0, 0, null)));

        BracketService service = new BracketService(repository);
        String message = service.vote(5L, "a");

        verify(repository).addVote(5L, true);
        verify(repository, never()).setWinner(anyLong(), anyLong());
        assertTrue(message.contains("2 more votes"));
    }

    @Test
    void theThirdVoteDecidesTheMatch() {
        BracketRepository repository = mock(BracketRepository.class);
        MatchupRow row = matchup(5L, 1, 101L, 102L, 1, 1, null);
        when(repository.findMatchup(5L)).thenReturn(Optional.of(row));
        // After the vote the round has two decided matches.
        when(repository.findMatchups(BRACKET_ID)).thenReturn(List.of(
                matchup(4L, 1, 111L, 112L, 2, 1, 111L),
                matchup(5L, 1, 101L, 102L, 1, 2, 102L)));

        BracketService service = new BracketService(repository);
        String message = service.vote(5L, "b");

        verify(repository).addVote(5L, false);
        verify(repository).setWinner(5L, 102L);
        assertEquals("Round 1 is done. Round 2 is on.", message);
    }

    @Test
    void aDecidedMatchCannotBeVotedAgain() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findMatchup(5L)).thenReturn(Optional.of(matchup(5L, 1, 101L, 102L, 3, 0, 101L)));

        BracketService service = new BracketService(repository);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.vote(5L, "b"));

        assertEquals("This match is already decided. Vote on the open match.", ex.getMessage());
        verify(repository, never()).addVote(anyLong(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void anUnknownMatchAndABadSideAreRejected() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findMatchup(99L)).thenReturn(Optional.empty());

        BracketService service = new BracketService(repository);

        assertEquals("That match does not exist.",
                assertThrows(IllegalArgumentException.class, () -> service.vote(99L, "a")).getMessage());
        assertEquals("Please pick a film to vote for.",
                assertThrows(IllegalArgumentException.class, () -> service.vote(5L, "x")).getMessage());
        assertEquals("That match does not exist.",
                assertThrows(IllegalArgumentException.class, () -> service.vote(null, "a")).getMessage());
    }

    // --------------------------------------------------------- round advance

    @Test
    void aFinishedRoundBuildsTheNextRoundFromTheWinners() {
        BracketRepository repository = mock(BracketRepository.class);
        MatchupRow last = matchup(4L, 1, 104L, 105L, 1, 1, null);
        when(repository.findMatchup(4L)).thenReturn(Optional.of(last));
        when(repository.findMatchups(BRACKET_ID)).thenReturn(List.of(
                matchup(1L, 1, 101L, 102L, 2, 1, 101L),
                matchup(2L, 1, 103L, 104L, 0, 3, 104L),
                matchup(3L, 1, 105L, 106L, 3, 0, 105L),
                matchup(4L, 1, 107L, 108L, 0, 2, 108L)));

        BracketService service = new BracketService(repository);
        service.vote(4L, "b");

        // Winners in order: 101, 104, 105, 108 -> two round-2 matches.
        verify(repository).insertMatchup(BRACKET_ID, 2, 101L, 104L);
        verify(repository).insertMatchup(BRACKET_ID, 2, 105L, 108L);
        verify(repository).updateProgress(BRACKET_ID, 2, BracketRepository.STATUS_ACTIVE);
    }

    @Test
    void aHalfFinishedRoundDoesNotBuildTheNextRound() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findMatchup(2L)).thenReturn(Optional.of(matchup(2L, 1, 103L, 104L, 1, 1, null)));
        when(repository.findMatchups(BRACKET_ID)).thenReturn(List.of(
                matchup(1L, 1, 101L, 102L, 2, 1, 101L),
                matchup(2L, 1, 103L, 104L, 2, 1, 103L),
                matchup(3L, 1, 105L, 106L, 0, 0, null),
                matchup(4L, 1, 107L, 108L, 0, 0, null)));

        BracketService service = new BracketService(repository);
        String message = service.vote(2L, "a");

        assertEquals("Vote saved. The next match is ready.", message);
        verify(repository, never()).insertMatchup(anyLong(), eq(2), anyLong(), anyLong());
        verify(repository, never()).updateProgress(anyLong(), org.mockito.ArgumentMatchers.anyInt(), anyString());
    }

    // -------------------------------------------------------------- champion

    @Test
    void theFinalWinnerCompletesTheBracket() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findMatchup(7L)).thenReturn(Optional.of(matchup(7L, 3, 101L, 105L, 1, 1, null)));
        when(repository.findMatchups(BRACKET_ID)).thenReturn(List.of(
                matchup(7L, 3, 101L, 105L, 2, 1, 101L)));

        BracketService service = new BracketService(repository);
        String message = service.vote(7L, "a");

        verify(repository).setWinner(7L, 101L);
        verify(repository).updateProgress(BRACKET_ID, 3, BracketRepository.STATUS_COMPLETE);
        assertTrue(message.contains("champion"));
    }

    @Test
    void aCompleteBracketShowsTheChampionAndNoMatch() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findBracket()).thenReturn(Optional.of(bracket(3, "COMPLETE")));
        when(repository.findMatchups(BRACKET_ID)).thenReturn(List.of(
                matchup(7L, 3, 101L, 105L, 1, 2, 105L)));

        BracketService service = new BracketService(repository);
        BracketPage page = service.getPage();

        assertTrue(page.isComplete());
        assertEquals("Film 105", page.getChampionTitle());
        assertEquals("https://image.tmdb.org/t/p/w500/p105.jpg", page.getChampionPosterUrl());
        assertNull(page.getCurrent());
        assertNotNull(page.getLastResult());
    }

    // ------------------------------------------------------------ start over

    @Test
    void startOverClearsOnlyThisBracketAndRebuildsRoundOne() {
        BracketRepository repository = mock(BracketRepository.class);
        when(repository.findBracket()).thenReturn(Optional.of(bracket(3, "COMPLETE")));
        when(repository.findSeedFilms(8)).thenReturn(films(8, 1));

        BracketService service = new BracketService(repository);
        service.startOver();

        verify(repository).deleteMatchups(BRACKET_ID);
        verify(repository).updateProgress(BRACKET_ID, 1, BracketRepository.STATUS_ACTIVE);
        verify(repository, times(4)).insertMatchup(eq(BRACKET_ID), eq(1), anyLong(), anyLong());
    }

    // ---------------------------------------------------------------- helpers

    private static BracketRow bracket(int currentRound, String status) {
        BracketRow row = new BracketRow();
        row.setId(BRACKET_ID);
        row.setTitle("CineCircle Showdown");
        row.setCurrentRound(currentRound);
        row.setStatus(status);
        return row;
    }

    private static MatchupRow matchup(long id, int round, long mediaA, long mediaB,
                                      int votesA, int votesB, Long winner) {
        MatchupRow row = new MatchupRow();
        row.setId(id);
        row.setBracketId(BRACKET_ID);
        row.setRoundNumber(round);
        row.setMediaAId(mediaA);
        row.setMediaBId(mediaB);
        row.setVotesA(votesA);
        row.setVotesB(votesB);
        row.setWinnerMediaId(winner);
        row.setTitleA("Film " + mediaA);
        row.setTitleB("Film " + mediaB);
        row.setPosterA("/p" + mediaA + ".jpg");
        row.setPosterB("/p" + mediaB + ".jpg");
        return row;
    }

    private static List<FilmRow> films(int count, long firstId) {
        List<FilmRow> films = new ArrayList<>();
        for (long id = firstId; id < firstId + count; id++) {
            FilmRow film = new FilmRow();
            film.setId(id);
            film.setTitle("Film " + id);
            film.setPosterPath("/p" + id + ".jpg");
            films.add(film);
        }
        return films;
    }

    /** Four open round-1 matches, one film per place. */
    private static List<MatchupRow> roundOne(int matchCount) {
        List<MatchupRow> rows = new ArrayList<>();
        for (int i = 0; i < matchCount; i++) {
            long mediaA = 100L + (i * 2L);
            rows.add(matchup(i + 1L, 1, mediaA, mediaA + 1, 0, 0, null));
        }
        return rows;
    }
}
