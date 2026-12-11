package com.cinecircle.service;

import com.cinecircle.repository.BracketRepository;
import com.cinecircle.repository.BracketRepository.BracketRow;
import com.cinecircle.repository.BracketRepository.FilmRow;
import com.cinecircle.repository.BracketRepository.MatchupRow;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Business rules for Feature F19 (showdown brackets).
 *
 * A bracket holds eight films: 4 matches in round 1, 2 in round 2 and 1 final.
 * Three votes decide a match, so there is never a tie. The film with more votes
 * wins that match and moves to the next round. The last winner is the champion.
 */
@Service
public class BracketService {

    public static final int BRACKET_SIZE = 8;
    public static final int ROUNDS = 3;
    public static final int VOTES_TO_WIN = 3;

    private static final String BRACKET_TITLE = "CineCircle Showdown";
    private static final String POSTER_BASE = "https://image.tmdb.org/t/p/w500";

    private final BracketRepository bracketRepository;

    public BracketService(BracketRepository bracketRepository) {
        this.bracketRepository = bracketRepository;
    }

    /**
     * Reads the bracket page. On the very first visit it creates the bracket and round 1.
     */
    public BracketPage getPage() {
        BracketRow bracket = bracketRepository.findBracket().orElse(null);
        if (bracket == null) {
            bracket = startBracket();
            if (bracket == null) {
                BracketPage page = new BracketPage();
                page.setEmpty(true);
                page.setEmptyMessage("CineCircle needs at least 8 films with posters to start a bracket. "
                        + "Import films on the TMDB Search page, then come back.");
                return page;
            }
        }
        return buildPage(bracket);
    }

    /**
     * Saves one vote. When the match has three votes the winner moves on.
     * Returns a plain sentence for the page.
     */
    public String vote(Long matchupId, String side) {
        if (matchupId == null) {
            throw new IllegalArgumentException("That match does not exist.");
        }
        boolean sideA;
        if ("a".equalsIgnoreCase(side)) {
            sideA = true;
        } else if ("b".equalsIgnoreCase(side)) {
            sideA = false;
        } else {
            throw new IllegalArgumentException("Please pick a film to vote for.");
        }

        MatchupRow row = bracketRepository.findMatchup(matchupId)
                .orElseThrow(() -> new IllegalArgumentException("That match does not exist."));
        if (row.getWinnerMediaId() != null) {
            throw new IllegalArgumentException("This match is already decided. Vote on the open match.");
        }

        bracketRepository.addVote(matchupId, sideA);
        int votesA = row.getVotesA() + (sideA ? 1 : 0);
        int votesB = row.getVotesB() + (sideA ? 0 : 1);
        int left = VOTES_TO_WIN - votesA - votesB;
        if (left > 0) {
            return "Vote saved. " + left + (left == 1 ? " more vote decides this match." : " more votes decide this match.");
        }

        Long winnerId = votesA > votesB ? row.getMediaAId() : row.getMediaBId();
        bracketRepository.setWinner(matchupId, winnerId);
        return advance(row.getBracketId(), row.getRoundNumber());
    }

    /**
     * Clears the matchups of this bracket and builds round 1 again.
     */
    public void startOver() {
        BracketRow bracket = bracketRepository.findBracket().orElse(null);
        if (bracket == null) {
            return;
        }
        bracketRepository.deleteMatchups(bracket.getId());
        bracketRepository.updateProgress(bracket.getId(), 1, BracketRepository.STATUS_ACTIVE);

        List<FilmRow> films = bracketRepository.findSeedFilms(BRACKET_SIZE);
        if (films.size() < BRACKET_SIZE) {
            return;
        }
        insertRound(bracket.getId(), 1, filmIds(films));
    }

    // ------------------------------------------------------------- page build

    private BracketPage buildPage(BracketRow bracket) {
        List<MatchupRow> rows = bracketRepository.findMatchups(bracket.getId());

        BracketPage page = new BracketPage();
        page.setComplete(BracketRepository.STATUS_COMPLETE.equals(bracket.getStatus()));
        page.setLastResult(lastVoted(rows) == null ? null : viewOf(lastVoted(rows), rows));

        MatchupRow champion = championRow(rows);
        if (champion != null) {
            boolean aWins = champion.getMediaAId() != null
                    && champion.getMediaAId().equals(champion.getWinnerMediaId());
            page.setChampionTitle(aWins ? champion.getTitleA() : champion.getTitleB());
            page.setChampionPosterUrl(posterUrl(aWins ? champion.getPosterA() : champion.getPosterB()));
        }

        MatchupRow current = firstOpen(rows);
        if (!page.isComplete() && current != null) {
            page.setCurrent(viewOf(current, rows));
        }
        return page;
    }

    /** Creates the bracket and round 1. Returns null when the catalog has too few films. */
    private BracketRow startBracket() {
        List<FilmRow> films = bracketRepository.findSeedFilms(BRACKET_SIZE);
        if (films.size() < BRACKET_SIZE) {
            return null;
        }
        Long bracketId = bracketRepository.createBracket(BRACKET_TITLE);
        insertRound(bracketId, 1, filmIds(films));

        BracketRow row = new BracketRow();
        row.setId(bracketId);
        row.setTitle(BRACKET_TITLE);
        row.setCurrentRound(1);
        row.setStatus(BracketRepository.STATUS_ACTIVE);
        return row;
    }

    /**
     * Called after a match was decided. When the round is finished, the winners move on.
     */
    private String advance(Long bracketId, int roundNumber) {
        List<MatchupRow> roundRows = rowsOf(bracketRepository.findMatchups(bracketId), roundNumber);
        if (!allDecided(roundRows)) {
            return "Vote saved. The next match is ready.";
        }
        if (roundNumber >= ROUNDS) {
            bracketRepository.updateProgress(bracketId, roundNumber, BracketRepository.STATUS_COMPLETE);
            return "The final is decided. We have a champion.";
        }

        List<Long> winners = new ArrayList<>();
        for (MatchupRow row : roundRows) {
            winners.add(row.getWinnerMediaId());
        }
        insertRound(bracketId, roundNumber + 1, winners);
        bracketRepository.updateProgress(bracketId, roundNumber + 1, BracketRepository.STATUS_ACTIVE);

        if (roundNumber == ROUNDS - 1) {
            return "Round " + roundNumber + " is done. The final is on.";
        }
        return "Round " + roundNumber + " is done. Round " + (roundNumber + 1) + " is on.";
    }

    private void insertRound(Long bracketId, int roundNumber, List<Long> mediaIds) {
        for (int i = 0; i + 1 < mediaIds.size(); i += 2) {
            bracketRepository.insertMatchup(bracketId, roundNumber, mediaIds.get(i), mediaIds.get(i + 1));
        }
    }

    // ------------------------------------------------------------- small rules

    private static List<Long> filmIds(List<FilmRow> films) {
        List<Long> ids = new ArrayList<>();
        for (FilmRow film : films) {
            ids.add(film.getId());
        }
        return ids;
    }

    private static List<MatchupRow> rowsOf(List<MatchupRow> rows, int roundNumber) {
        List<MatchupRow> result = new ArrayList<>();
        for (MatchupRow row : rows) {
            if (row.getRoundNumber() == roundNumber) {
                result.add(row);
            }
        }
        return result;
    }

    private static boolean allDecided(List<MatchupRow> rows) {
        if (rows.isEmpty()) {
            return false;
        }
        for (MatchupRow row : rows) {
            if (row.getWinnerMediaId() == null) {
                return false;
            }
        }
        return true;
    }

    /** The open match of the earliest round, or null when every match is decided. */
    private static MatchupRow firstOpen(List<MatchupRow> rows) {
        MatchupRow best = null;
        for (MatchupRow row : rows) {
            if (row.getWinnerMediaId() != null) {
                continue;
            }
            if (best == null || row.getRoundNumber() < best.getRoundNumber()) {
                best = row;
            }
        }
        return best;
    }

    /** The last match that got a vote, so the page can show its bars. */
    private static MatchupRow lastVoted(List<MatchupRow> rows) {
        MatchupRow best = null;
        for (MatchupRow row : rows) {
            if (row.getVotesA() + row.getVotesB() == 0) {
                continue;
            }
            if (best == null || row.getId() > best.getId()) {
                best = row;
            }
        }
        return best;
    }

    private static MatchupRow championRow(List<MatchupRow> rows) {
        for (MatchupRow row : rows) {
            if (row.getRoundNumber() == ROUNDS && row.getWinnerMediaId() != null) {
                return row;
            }
        }
        return null;
    }

    /** How many matches one round has: round 1 has 4, round 2 has 2, the final has 1. */
    public static int matchesInRound(int roundNumber) {
        return BRACKET_SIZE >> roundNumber;
    }

    private static int matchNumberInRound(List<MatchupRow> rows, MatchupRow target) {
        int position = 0;
        for (MatchupRow row : rows) {
            if (row.getRoundNumber() != target.getRoundNumber()) {
                continue;
            }
            position++;
            if (row.getId() != null && row.getId().equals(target.getId())) {
                return position;
            }
        }
        return position;
    }

    private static String posterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return null;
        }
        return POSTER_BASE + posterPath;
    }

    private static String voteLabel(int votes) {
        return votes + (votes == 1 ? " vote" : " votes");
    }

    private static int percent(int votes, int total) {
        if (total == 0) {
            return 0;
        }
        return Math.round(votes * 100f / total);
    }

    private static MatchupView viewOf(MatchupRow row, List<MatchupRow> allRows) {
        int total = row.getVotesA() + row.getVotesB();
        boolean aWins = row.getMediaAId() != null && row.getMediaAId().equals(row.getWinnerMediaId());
        boolean decided = row.getWinnerMediaId() != null;

        MatchupView view = new MatchupView();
        view.setId(row.getId());
        view.setRoundNumber(row.getRoundNumber());
        view.setMatchNumber(matchNumberInRound(allRows, row));
        view.setMatchCount(matchesInRound(row.getRoundNumber()));
        view.setLabel("Round " + row.getRoundNumber() + ", Match "
                + view.getMatchNumber() + " of " + view.getMatchCount());
        view.setTitleA(text(row.getTitleA()));
        view.setTitleB(text(row.getTitleB()));
        view.setPosterUrlA(posterUrl(row.getPosterA()));
        view.setPosterUrlB(posterUrl(row.getPosterB()));
        view.setVotesA(row.getVotesA());
        view.setVotesB(row.getVotesB());
        view.setVotesALabel(voteLabel(row.getVotesA()));
        view.setVotesBLabel(voteLabel(row.getVotesB()));
        view.setPercentA(percent(row.getVotesA(), total));
        view.setPercentB(percent(row.getVotesB(), total));
        view.setDecided(decided);
        if (decided) {
            view.setWinnerTitle(aWins ? text(row.getTitleA()) : text(row.getTitleB()));
        }
        return view;
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "Untitled" : value;
    }

    // ------------------------------------------------------------- view models

    /** Everything the brackets page renders. */
    public static class BracketPage {
        private boolean empty;
        private String emptyMessage;
        private boolean complete;
        private String championTitle;
        private String championPosterUrl;
        private MatchupView current;
        private MatchupView lastResult;

        public boolean isEmpty() { return empty; }
        public void setEmpty(boolean empty) { this.empty = empty; }

        public String getEmptyMessage() { return emptyMessage; }
        public void setEmptyMessage(String emptyMessage) { this.emptyMessage = emptyMessage; }

        public boolean isComplete() { return complete; }
        public void setComplete(boolean complete) { this.complete = complete; }

        public String getChampionTitle() { return championTitle; }
        public void setChampionTitle(String championTitle) { this.championTitle = championTitle; }

        public String getChampionPosterUrl() { return championPosterUrl; }
        public void setChampionPosterUrl(String championPosterUrl) { this.championPosterUrl = championPosterUrl; }

        public MatchupView getCurrent() { return current; }
        public void setCurrent(MatchupView current) { this.current = current; }

        public MatchupView getLastResult() { return lastResult; }
        public void setLastResult(MatchupView lastResult) { this.lastResult = lastResult; }
    }

    /** One match as the page shows it: two films, their votes and the bars. */
    public static class MatchupView {
        private Long id;
        private int roundNumber;
        private int matchNumber;
        private int matchCount;
        private String label;
        private String titleA;
        private String titleB;
        private String posterUrlA;
        private String posterUrlB;
        private int votesA;
        private int votesB;
        private String votesALabel;
        private String votesBLabel;
        private int percentA;
        private int percentB;
        private boolean decided;
        private String winnerTitle;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public int getRoundNumber() { return roundNumber; }
        public void setRoundNumber(int roundNumber) { this.roundNumber = roundNumber; }

        public int getMatchNumber() { return matchNumber; }
        public void setMatchNumber(int matchNumber) { this.matchNumber = matchNumber; }

        public int getMatchCount() { return matchCount; }
        public void setMatchCount(int matchCount) { this.matchCount = matchCount; }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }

        public String getTitleA() { return titleA; }
        public void setTitleA(String titleA) { this.titleA = titleA; }

        public String getTitleB() { return titleB; }
        public void setTitleB(String titleB) { this.titleB = titleB; }

        public String getPosterUrlA() { return posterUrlA; }
        public void setPosterUrlA(String posterUrlA) { this.posterUrlA = posterUrlA; }

        public String getPosterUrlB() { return posterUrlB; }
        public void setPosterUrlB(String posterUrlB) { this.posterUrlB = posterUrlB; }

        public int getVotesA() { return votesA; }
        public void setVotesA(int votesA) { this.votesA = votesA; }

        public int getVotesB() { return votesB; }
        public void setVotesB(int votesB) { this.votesB = votesB; }

        public String getVotesALabel() { return votesALabel; }
        public void setVotesALabel(String votesALabel) { this.votesALabel = votesALabel; }

        public String getVotesBLabel() { return votesBLabel; }
        public void setVotesBLabel(String votesBLabel) { this.votesBLabel = votesBLabel; }

        public int getPercentA() { return percentA; }
        public void setPercentA(int percentA) { this.percentA = percentA; }

        public int getPercentB() { return percentB; }
        public void setPercentB(int percentB) { this.percentB = percentB; }

        public boolean isDecided() { return decided; }
        public void setDecided(boolean decided) { this.decided = decided; }

        public String getWinnerTitle() { return winnerTitle; }
        public void setWinnerTitle(String winnerTitle) { this.winnerTitle = winnerTitle; }
    }
}
