package com.cinecircle.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Explicit SQL repository for Feature F19 (showdown brackets).
 *
 * The schema file (locked) gives two tables:
 * tournament_brackets: id, title, current_round, status
 * bracket_matchups:    id, bracket_id, round_number, media_a_id, media_b_id,
 *                      votes_a, votes_b, winner_media_id
 *
 * This repository stores one bracket row and one row per matchup.
 * vote counts live in votes_a and votes_b. The winner is written to winner_media_id.
 */
@Repository
public class BracketRepository {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_COMPLETE = "COMPLETE";

    private final JdbcTemplate jdbcTemplate;

    public BracketRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static final RowMapper<BracketRow> BRACKET_MAPPER = (rs, rowNum) -> {
        BracketRow row = new BracketRow();
        row.setId(rs.getLong("id"));
        row.setTitle(rs.getString("title"));
        row.setCurrentRound(rs.getInt("current_round"));
        row.setStatus(rs.getString("status"));
        return row;
    };

    private static final String MATCHUP_SQL =
            "SELECT m.id, m.bracket_id, m.round_number, m.media_a_id, m.media_b_id, "
            + "m.votes_a, m.votes_b, m.winner_media_id, "
            + "a.title AS title_a, a.poster_path AS poster_a, "
            + "b.title AS title_b, b.poster_path AS poster_b "
            + "FROM bracket_matchups m "
            + "LEFT JOIN media_items a ON a.id = m.media_a_id "
            + "LEFT JOIN media_items b ON b.id = m.media_b_id ";

    private static final RowMapper<MatchupRow> MATCHUP_MAPPER = (rs, rowNum) -> {
        MatchupRow row = new MatchupRow();
        row.setId(rs.getLong("id"));
        row.setBracketId(rs.getLong("bracket_id"));
        row.setRoundNumber(rs.getInt("round_number"));
        row.setMediaAId(longOrNull(rs, "media_a_id"));
        row.setMediaBId(longOrNull(rs, "media_b_id"));
        row.setVotesA(rs.getInt("votes_a"));
        row.setVotesB(rs.getInt("votes_b"));
        row.setWinnerMediaId(longOrNull(rs, "winner_media_id"));
        row.setTitleA(rs.getString("title_a"));
        row.setPosterA(rs.getString("poster_a"));
        row.setTitleB(rs.getString("title_b"));
        row.setPosterB(rs.getString("poster_b"));
        return row;
    };

    private static final RowMapper<FilmRow> FILM_MAPPER = (rs, rowNum) -> {
        FilmRow row = new FilmRow();
        row.setId(rs.getLong("id"));
        row.setTitle(rs.getString("title"));
        row.setPosterPath(rs.getString("poster_path"));
        return row;
    };

    private static Long longOrNull(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    /**
     * Returns the bracket that the page shows, or empty when no bracket exists yet.
     * One demo bracket is enough, so the newest row wins.
     */
    public Optional<BracketRow> findBracket() {
        String sql = "SELECT id, title, current_round, status FROM tournament_brackets "
                + "ORDER BY id DESC LIMIT 1";
        return jdbcTemplate.query(sql, BRACKET_MAPPER).stream().findFirst();
    }

    public Long createBracket(String title) {
        String sql = "INSERT INTO tournament_brackets (title, current_round, status) "
                + "VALUES (?, 1, 'ACTIVE') RETURNING id";
        return jdbcTemplate.queryForObject(sql, Long.class, title);
    }

    /**
     * Saves the round the bracket is on and the bracket status.
     */
    public int updateProgress(Long bracketId, int currentRound, String status) {
        String sql = "UPDATE tournament_brackets SET current_round = ?, status = ? WHERE id = ?";
        return jdbcTemplate.update(sql, currentRound, status, bracketId);
    }

    /**
     * The first films of the catalog, used to fill the eight bracket places.
     * Only films with a poster are taken, so the page has a picture for every place.
     */
    public List<FilmRow> findSeedFilms(int limit) {
        String sql = "SELECT id, title, poster_path FROM media_items "
                + "WHERE poster_path IS NOT NULL AND poster_path <> '' "
                + "ORDER BY id LIMIT ?";
        return jdbcTemplate.query(sql, FILM_MAPPER, limit);
    }

    public List<MatchupRow> findMatchups(Long bracketId) {
        String sql = MATCHUP_SQL + "WHERE m.bracket_id = ? ORDER BY m.round_number, m.id";
        return jdbcTemplate.query(sql, MATCHUP_MAPPER, bracketId);
    }

    public Optional<MatchupRow> findMatchup(Long matchupId) {
        String sql = MATCHUP_SQL + "WHERE m.id = ?";
        return jdbcTemplate.query(sql, MATCHUP_MAPPER, matchupId).stream().findFirst();
    }

    public Long insertMatchup(Long bracketId, int roundNumber, Long mediaAId, Long mediaBId) {
        String sql = "INSERT INTO bracket_matchups (bracket_id, round_number, media_a_id, media_b_id, votes_a, votes_b) "
                + "VALUES (?, ?, ?, ?, 0, 0) RETURNING id";
        return jdbcTemplate.queryForObject(sql, Long.class, bracketId, roundNumber, mediaAId, mediaBId);
    }

    /**
     * Adds one vote to side A (true) or side B (false).
     */
    public int addVote(Long matchupId, boolean sideA) {
        String sql = sideA
                ? "UPDATE bracket_matchups SET votes_a = votes_a + 1 WHERE id = ?"
                : "UPDATE bracket_matchups SET votes_b = votes_b + 1 WHERE id = ?";
        return jdbcTemplate.update(sql, matchupId);
    }

    public int setWinner(Long matchupId, Long winnerMediaId) {
        String sql = "UPDATE bracket_matchups SET winner_media_id = ? WHERE id = ?";
        return jdbcTemplate.update(sql, winnerMediaId, matchupId);
    }

    /**
     * Removes every matchup of one bracket. Other brackets are not touched.
     */
    public int deleteMatchups(Long bracketId) {
        return jdbcTemplate.update("DELETE FROM bracket_matchups WHERE bracket_id = ?", bracketId);
    }

    /** One row of tournament_brackets. */
    public static class BracketRow {
        private Long id;
        private String title;
        private int currentRound;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public int getCurrentRound() { return currentRound; }
        public void setCurrentRound(int currentRound) { this.currentRound = currentRound; }

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    /** One row of bracket_matchups, with both film titles and posters joined in. */
    public static class MatchupRow {
        private Long id;
        private Long bracketId;
        private int roundNumber;
        private Long mediaAId;
        private Long mediaBId;
        private int votesA;
        private int votesB;
        private Long winnerMediaId;
        private String titleA;
        private String posterA;
        private String titleB;
        private String posterB;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public Long getBracketId() { return bracketId; }
        public void setBracketId(Long bracketId) { this.bracketId = bracketId; }

        public int getRoundNumber() { return roundNumber; }
        public void setRoundNumber(int roundNumber) { this.roundNumber = roundNumber; }

        public Long getMediaAId() { return mediaAId; }
        public void setMediaAId(Long mediaAId) { this.mediaAId = mediaAId; }

        public Long getMediaBId() { return mediaBId; }
        public void setMediaBId(Long mediaBId) { this.mediaBId = mediaBId; }

        public int getVotesA() { return votesA; }
        public void setVotesA(int votesA) { this.votesA = votesA; }

        public int getVotesB() { return votesB; }
        public void setVotesB(int votesB) { this.votesB = votesB; }

        public Long getWinnerMediaId() { return winnerMediaId; }
        public void setWinnerMediaId(Long winnerMediaId) { this.winnerMediaId = winnerMediaId; }

        public String getTitleA() { return titleA; }
        public void setTitleA(String titleA) { this.titleA = titleA; }

        public String getPosterA() { return posterA; }
        public void setPosterA(String posterA) { this.posterA = posterA; }

        public String getTitleB() { return titleB; }
        public void setTitleB(String titleB) { this.titleB = titleB; }

        public String getPosterB() { return posterB; }
        public void setPosterB(String posterB) { this.posterB = posterB; }
    }

    /** One film of the catalog: just what the bracket page needs. */
    public static class FilmRow {
        private Long id;
        private String title;
        private String posterPath;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getPosterPath() { return posterPath; }
        public void setPosterPath(String posterPath) { this.posterPath = posterPath; }
    }
}
