package com.cinecircle.repository;

import com.cinecircle.model.EpisodeReview;
import com.cinecircle.model.EpisodeReviewSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Explicit SQL repository for isolated per-episode 5-category reviews ({@code episode_reviews}).
 * Never reads or modifies the title-level {@code reviews} table.
 */
@Repository
public class EpisodeReviewRepository {

    private static final int MAX_EPISODE_TITLE_LENGTH = 200;
    private static final int DEFAULT_EPISODE_RUNTIME = 45;

    private static final RowMapper<EpisodeReviewSummary> SUMMARY_ROW_MAPPER =
            (rs, rowNum) -> mapEpisodeReviewSummary(rs);

    private static final RowMapper<EpisodeReview> REVIEW_ROW_MAPPER =
            (rs, rowNum) -> mapEpisodeReview(rs);

    private record EpisodeBatchRow(int seasonNumber, int episodeNumber, String title, int runtimeMinutes) {
    }

    private final JdbcTemplate jdbcTemplate;

    public EpisodeReviewRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Fetches all regular episodes ({@code season_number > 0}) for a TV series alongside
     * aggregated community 5-category averages and the current user's score in a single query.
     */
    public List<EpisodeReviewSummary> findEpisodeSummariesBySeriesId(Long seriesMediaId, Long currentUserId) {
        if (seriesMediaId == null) {
            return List.of();
        }
        String sql = buildEpisodeSummarySql(false);
        return jdbcTemplate.query(
                sql,
                SUMMARY_ROW_MAPPER,
                seriesMediaId,
                new SqlParameterValue(Types.BIGINT, currentUserId)
        );
    }

    /**
     * Fetches a single episode scoped to {@code seriesMediaId} with community 5-category stats,
     * the logged-in user's score, and adjacent Prev/Next episode IDs in a single query.
     */
    public Optional<EpisodeReviewSummary> findEpisodeSummaryById(Long seriesMediaId,
                                                                 Long episodeId,
                                                                 Long currentUserId) {
        if (seriesMediaId == null || episodeId == null) {
            return Optional.empty();
        }
        String sql = buildEpisodeSummarySql(true);
        List<EpisodeReviewSummary> results = jdbcTemplate.query(
                sql,
                SUMMARY_ROW_MAPPER,
                seriesMediaId,
                new SqlParameterValue(Types.BIGINT, currentUserId),
                episodeId
        );
        return results.stream().findFirst();
    }

    /**
     * Returns all reviews written for a specific episode ordered from most recent watch.
     */
    public List<EpisodeReview> findReviewsByEpisodeId(Long episodeId) {
        if (episodeId == null) {
            return List.of();
        }
        String sql = "SELECT er.id, er.user_id, er.episode_id, er.story_score, er.acting_score, "
                + "er.visuals_score, er.music_score, er.rewatch_score, er.overall_score, "
                + "er.review_text, er.watched_date, er.created_at, "
                + "er.contains_spoilers, er.report_count, er.is_quarantined, er.moderation_status, "
                + "u.name AS author_name "
                + "FROM episode_reviews er "
                + "JOIN users u ON u.id = er.user_id "
                + "WHERE er.episode_id = ? "
                + "ORDER BY er.watched_date DESC, er.created_at DESC, er.id DESC";
        return jdbcTemplate.query(sql, REVIEW_ROW_MAPPER, episodeId);
    }

    /**
     * Counts cached regular episodes ({@code season_number > 0}) for a TV series.
     */
    public int countEpisodesForSeries(Long seriesMediaId) {
        if (seriesMediaId == null) {
            return 0;
        }
        String sql = "SELECT COUNT(*) FROM episodes WHERE series_media_id = ? AND season_number > 0";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, seriesMediaId);
        return count != null ? count : 0;
    }

    /**
     * Reads {@code tmdb_id} from {@code media_items} only when the row is a TV series.
     */
    public Optional<String> findTmdbIdForSeries(Long seriesMediaId) {
        if (seriesMediaId == null) {
            return Optional.empty();
        }
        String sql = "SELECT tmdb_id FROM media_items "
                + "WHERE id = ? AND UPPER(media_type) IN ('SERIES', 'TV')";
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("tmdb_id"), seriesMediaId)
                .stream()
                .filter(tmdbId -> tmdbId != null && !tmdbId.isBlank())
                .findFirst();
    }

    /**
     * Creates or updates the current user's single review for an episode via PostgreSQL {@code ON CONFLICT}.
     */
    public int upsertEpisodeReview(EpisodeReview review) {
        if (review == null || review.getUserId() == null || review.getEpisodeId() == null) {
            return 0;
        }
        Date watchedSqlDate = Date.valueOf(
                review.getWatchedDate() != null ? review.getWatchedDate() : LocalDate.now()
        );
        String modStatus = (review.getModerationStatus() == null || review.getModerationStatus().isBlank())
                ? "CLEAN"
                : review.getModerationStatus();
        String sql = "INSERT INTO episode_reviews ("
                + "user_id, episode_id, story_score, acting_score, visuals_score, "
                + "music_score, rewatch_score, overall_score, review_text, watched_date, "
                + "contains_spoilers, is_quarantined, moderation_status, risk_score, risk_clues"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (user_id, episode_id) DO UPDATE SET "
                + "story_score = EXCLUDED.story_score, "
                + "acting_score = EXCLUDED.acting_score, "
                + "visuals_score = EXCLUDED.visuals_score, "
                + "music_score = EXCLUDED.music_score, "
                + "rewatch_score = EXCLUDED.rewatch_score, "
                + "overall_score = EXCLUDED.overall_score, "
                + "review_text = EXCLUDED.review_text, "
                + "watched_date = EXCLUDED.watched_date, "
                + "contains_spoilers = CASE WHEN episode_reviews.moderation_status = 'MOD_LOCKED_SPOILER' THEN TRUE ELSE EXCLUDED.contains_spoilers END, "
                + "is_quarantined = (episode_reviews.is_quarantined OR EXCLUDED.is_quarantined), "
                + "moderation_status = CASE WHEN EXCLUDED.is_quarantined THEN 'PRE_SHIELDED' "
                + "    WHEN episode_reviews.moderation_status = 'MOD_REDACTED' AND EXCLUDED.review_text IS NOT NULL THEN 'CLEAN' "
                + "    ELSE episode_reviews.moderation_status END, "
                + "risk_score = EXCLUDED.risk_score, risk_clues = EXCLUDED.risk_clues, "
                + "content_updated_at = CURRENT_TIMESTAMP";
        return jdbcTemplate.update(
                sql,
                review.getUserId(),
                review.getEpisodeId(),
                review.getStoryScore(),
                review.getActingScore(),
                review.getVisualsScore(),
                review.getMusicScore(),
                review.getRewatchScore(),
                review.getOverallScore(),
                review.getReviewText(),
                watchedSqlDate,
                review.isContainsSpoilers(),
                review.isQuarantined(),
                modStatus,
                review.getRiskScore(),
                review.getRiskClues()
        );
    }

    public Set<Long> findPendingReportedEpisodeReviewIdsByUser(Long userId, Long episodeId) {
        if (userId == null || episodeId == null) {
            return Set.of();
        }
        List<Long> ids = jdbcTemplate.query(
                "SELECT sr.episode_review_id FROM spoiler_reports sr "
                        + "JOIN episode_reviews er ON er.id = sr.episode_review_id "
                        + "WHERE sr.reporter_id = ? AND er.episode_id = ? AND sr.resolution_status = 'PENDING'",
                (rs, rn) -> rs.getLong("episode_review_id"),
                userId, episodeId
        );
        return new HashSet<>(ids);
    }

    /**
     * Deletes an episode review only if owned by {@code userId}.
     */
    public int deleteEpisodeReview(Long reviewId, Long userId) {
        if (reviewId == null || userId == null) {
            return 0;
        }
        String sql = "DELETE FROM episode_reviews WHERE id = ? AND user_id = ?";
        return jdbcTemplate.update(sql, reviewId, userId);
    }

    /**
     * Batch upserts episodes for a series in a single PostgreSQL {@code UNNEST} round-trip.
     */
    public int batchUpsertEpisodes(Long seriesMediaId,
                                   List<Integer> seasons,
                                   List<Integer> episodeNumbers,
                                   List<String> titles,
                                   List<Integer> runtimes) {
        if (seriesMediaId == null
                || seasons == null || seasons.isEmpty()
                || episodeNumbers == null || titles == null || runtimes == null) {
            return 0;
        }
        int inputSize = seasons.size();
        if (episodeNumbers.size() != inputSize || titles.size() != inputSize || runtimes.size() != inputSize) {
            throw new IllegalArgumentException("Episode batch lists must have equal size.");
        }

        Map<String, EpisodeBatchRow> deduplicated = new LinkedHashMap<>();
        for (int i = 0; i < inputSize; i++) {
            Integer seasonNum = seasons.get(i);
            Integer epNum = episodeNumbers.get(i);
            if (seasonNum == null || seasonNum <= 0 || epNum == null || epNum <= 0) {
                continue;
            }
            String rawTitle = titles.get(i);
            String cleanTitle = (rawTitle == null || rawTitle.isBlank())
                    ? "Episode " + epNum
                    : rawTitle.trim();
            if (cleanTitle.length() > MAX_EPISODE_TITLE_LENGTH) {
                cleanTitle = cleanTitle.substring(0, MAX_EPISODE_TITLE_LENGTH);
            }
            Integer rawRuntime = runtimes.get(i);
            int cleanRuntime = (rawRuntime != null && rawRuntime > 0) ? rawRuntime : DEFAULT_EPISODE_RUNTIME;

            deduplicated.put(seasonNum + ":" + epNum,
                    new EpisodeBatchRow(seasonNum, epNum, cleanTitle, cleanRuntime));
        }

        if (deduplicated.isEmpty()) {
            return 0;
        }

        int size = deduplicated.size();
        Integer[] seasonArray = new Integer[size];
        Integer[] episodeArray = new Integer[size];
        String[] titleArray = new String[size];
        Integer[] runtimeArray = new Integer[size];

        int idx = 0;
        for (EpisodeBatchRow row : deduplicated.values()) {
            seasonArray[idx] = row.seasonNumber();
            episodeArray[idx] = row.episodeNumber();
            titleArray[idx] = row.title();
            runtimeArray[idx] = row.runtimeMinutes();
            idx++;
        }

        String sql = "INSERT INTO episodes (series_media_id, season_number, episode_number, title, runtime_minutes) "
                + "SELECT ?, u.season_number, u.episode_number, u.title, u.runtime_minutes "
                + "FROM UNNEST(?::int[], ?::int[], ?::varchar[], ?::int[]) "
                + "    AS u(season_number, episode_number, title, runtime_minutes) "
                + "ON CONFLICT (series_media_id, season_number, episode_number) "
                + "DO UPDATE SET title = EXCLUDED.title, runtime_minutes = EXCLUDED.runtime_minutes";

        return jdbcTemplate.update(sql, ps -> {
            Connection con = ps.getConnection();
            ps.setLong(1, seriesMediaId);
            ps.setArray(2, con.createArrayOf("integer", seasonArray));
            ps.setArray(3, con.createArrayOf("integer", episodeArray));
            ps.setArray(4, con.createArrayOf("varchar", titleArray));
            ps.setArray(5, con.createArrayOf("integer", runtimeArray));
        });
    }

    private static String buildEpisodeSummarySql(boolean singleEpisode) {
        String tailClause = singleEpisode
                ? "WHERE oe.episode_id = ?"
                : "ORDER BY oe.season_number ASC, oe.episode_number ASC";
        return "WITH ordered_episodes AS ("
                + "    SELECT e.id AS episode_id, e.series_media_id, e.season_number, "
                + "        e.episode_number, e.title, e.runtime_minutes, "
                + "        LAG(e.id) OVER (ORDER BY e.season_number ASC, e.episode_number ASC) AS prev_episode_id, "
                + "        LEAD(e.id) OVER (ORDER BY e.season_number ASC, e.episode_number ASC) AS next_episode_id "
                + "    FROM episodes e "
                + "    WHERE e.series_media_id = ? AND e.season_number > 0"
                + "), "
                + "ep_stats AS ("
                + "    SELECT er.episode_id, "
                + "        COUNT(*)::int AS review_count, "
                + "        AVG(er.overall_score)::double precision AS avg_overall, "
                + "        AVG(er.story_score)::double precision AS avg_story, "
                + "        AVG(er.acting_score)::double precision AS avg_acting, "
                + "        AVG(er.visuals_score)::double precision AS avg_visuals, "
                + "        AVG(er.music_score)::double precision AS avg_music, "
                + "        AVG(er.rewatch_score)::double precision AS avg_rewatch "
                + "    FROM episode_reviews er "
                + "    JOIN ordered_episodes oe ON oe.episode_id = er.episode_id "
                + "    GROUP BY er.episode_id"
                + "), "
                + "my_ep_review AS ("
                + "    SELECT er.episode_id, er.overall_score AS user_overall_score "
                + "    FROM episode_reviews er "
                + "    JOIN ordered_episodes oe ON oe.episode_id = er.episode_id "
                + "    WHERE er.user_id = ?"
                + ") "
                + "SELECT oe.episode_id, oe.series_media_id, oe.season_number, oe.episode_number, "
                + "    oe.title, oe.runtime_minutes, "
                + "    m.title AS series_title, m.poster_path AS series_poster_path, "
                + "    m.release_year AS series_release_year, "
                + "    COALESCE(es.review_count, 0) AS review_count, "
                + "    es.avg_overall, es.avg_story, es.avg_acting, "
                + "    es.avg_visuals, es.avg_music, es.avg_rewatch, "
                + "    mer.user_overall_score, "
                + "    oe.prev_episode_id, oe.next_episode_id "
                + "FROM ordered_episodes oe "
                + "JOIN media_items m ON m.id = oe.series_media_id "
                + "LEFT JOIN ep_stats es ON es.episode_id = oe.episode_id "
                + "LEFT JOIN my_ep_review mer ON mer.episode_id = oe.episode_id "
                + tailClause;
    }

    private static EpisodeReviewSummary mapEpisodeReviewSummary(ResultSet rs) throws SQLException {
        EpisodeReviewSummary summary = new EpisodeReviewSummary();
        summary.setEpisodeId(rs.getLong("episode_id"));
        summary.setSeriesMediaId(rs.getLong("series_media_id"));
        summary.setSeasonNumber(rs.getInt("season_number"));
        summary.setEpisodeNumber(rs.getInt("episode_number"));
        summary.setTitle(rs.getString("title"));
        summary.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        summary.setSeriesTitle(rs.getString("series_title"));
        summary.setSeriesPosterPath(rs.getString("series_poster_path"));
        summary.setSeriesReleaseYear((Integer) rs.getObject("series_release_year"));
        summary.setReviewCount(rs.getInt("review_count"));
        summary.setAvgOverall(getNullableDouble(rs, "avg_overall"));
        summary.setAvgStory(getNullableDouble(rs, "avg_story"));
        summary.setAvgActing(getNullableDouble(rs, "avg_acting"));
        summary.setAvgVisuals(getNullableDouble(rs, "avg_visuals"));
        summary.setAvgMusic(getNullableDouble(rs, "avg_music"));
        summary.setAvgRewatch(getNullableDouble(rs, "avg_rewatch"));
        summary.setUserOverallScore(getNullableDouble(rs, "user_overall_score"));
        summary.setPrevEpisodeId(getNullableLong(rs, "prev_episode_id"));
        summary.setNextEpisodeId(getNullableLong(rs, "next_episode_id"));
        return summary;
    }

    private static EpisodeReview mapEpisodeReview(ResultSet rs) throws SQLException {
        EpisodeReview review = new EpisodeReview();
        review.setId(rs.getLong("id"));
        review.setUserId(rs.getLong("user_id"));
        review.setEpisodeId(rs.getLong("episode_id"));
        review.setStoryScore(rs.getInt("story_score"));
        review.setActingScore(rs.getInt("acting_score"));
        review.setVisualsScore(rs.getInt("visuals_score"));
        review.setMusicScore(rs.getInt("music_score"));
        review.setRewatchScore(rs.getInt("rewatch_score"));
        review.setOverallScore(rs.getDouble("overall_score"));
        review.setReviewText(rs.getString("review_text"));
        review.setContainsSpoilers(rs.getBoolean("contains_spoilers"));
        review.setReportCount(rs.getInt("report_count"));
        review.setQuarantined(rs.getBoolean("is_quarantined"));
        String modStatus = rs.getString("moderation_status");
        review.setModerationStatus(modStatus != null ? modStatus : "CLEAN");

        Date watchedSqlDate = rs.getDate("watched_date");
        if (watchedSqlDate != null) {
            review.setWatchedDate(watchedSqlDate.toLocalDate());
        }
        Timestamp createdAtTs = rs.getTimestamp("created_at");
        if (createdAtTs != null) {
            review.setCreatedAt(createdAtTs.toLocalDateTime());
        }
        review.setAuthorName(rs.getString("author_name"));
        return review;
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
