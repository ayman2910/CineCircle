package com.cinecircle.repository;

import com.cinecircle.model.DiscussionViewModels.DiscussionAuthorPost;
import com.cinecircle.model.DiscussionViewModels.HubMediaRollup;
import com.cinecircle.model.DiscussionViewModels.UserTitleContext;
import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.MediaItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Explicit SQL repository for Feature F16 (Spoiler-Locked Episode &amp; Ending Discussion Threads).
 *
 * <p>Uses Neon-optimized single-CTE rollups and author-joined reads without modifying
 * shared {@code DiscussionPostRepository}.
 */
@Repository
public class DiscussionRepository {

    private static final String WEIGHTED_OVERALL_SQL =
            "ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20 "
                    + "+ r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision";

    private static final RowMapper<HubMediaRollup> HUB_ROLLUP_MAPPER =
            (rs, rowNum) -> mapHubRollup(rs);

    private static final RowMapper<DiscussionAuthorPost> AUTHOR_POST_MAPPER =
            (rs, rowNum) -> mapAuthorPost(rs);

    private final JdbcTemplate jdbcTemplate;

    public DiscussionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Loads the entire catalog with per-user checkpoint/review state and unlocked vs. locked
     * discussion post counts in a single PostgreSQL CTE round-trip.
     */
    public List<HubMediaRollup> findHubMediaRollups(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = "WITH user_ep AS ("
                + "    SELECT ep.series_media_id, ep.highest_season, ep.highest_episode, "
                + "        ep.watch_status, ep.id AS ep_row_id "
                + "    FROM episode_progress ep "
                + "    WHERE ep.user_id = ?"
                + "), "
                + "user_rev AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, " + WEIGHTED_OVERALL_SQL + " AS overall_score, r.watched_date "
                + "    FROM reviews r "
                + "    WHERE r.user_id = ? "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "ep_counts AS ("
                + "    SELECT e.series_media_id, COUNT(*)::int AS ep_count "
                + "    FROM episodes e "
                + "    GROUP BY e.series_media_id"
                + "), "
                + "post_rollups AS ("
                + "    SELECT dp.media_id, "
                + "        COUNT(*)::int AS total_posts, "
                + "        COUNT(*) FILTER (WHERE dp.checkpoint_season = 0 AND dp.checkpoint_episode = 0)::int AS spoiler_free_posts, "
                + "        COUNT(*) FILTER (WHERE "
                + "            dp.author_id = ? "
                + "            OR ("
                + "                NOT dp.is_quarantined "
                + "                AND ("
                + "                    (dp.checkpoint_season = 0 AND dp.checkpoint_episode = 0) "
                + "                    OR ("
                + "                        UPPER(m_inner.media_type) IN ('SERIES', 'TV') "
                + "                        AND uep_inner.series_media_id IS NOT NULL "
                + "                        AND ("
                + "                            UPPER(uep_inner.watch_status) = 'COMPLETED' "
                + "                            OR dp.checkpoint_season < uep_inner.highest_season "
                + "                            OR (dp.checkpoint_season = uep_inner.highest_season "
                + "                                AND dp.checkpoint_episode <= uep_inner.highest_episode)"
                + "                        )"
                + "                    ) "
                + "                    OR ("
                + "                        UPPER(m_inner.media_type) NOT IN ('SERIES', 'TV') "
                + "                        AND urev_inner.media_id IS NOT NULL"
                + "                    )"
                + "                )"
                + "            )"
                + "        )::int AS unlocked_posts, "
                + "        COUNT(DISTINCT dp.author_id)::int AS participant_count, "
                + "        MAX(dp.created_at) AS latest_post_at "
                + "    FROM discussion_posts dp "
                + "    JOIN media_items m_inner ON m_inner.id = dp.media_id "
                + "    LEFT JOIN user_ep uep_inner ON uep_inner.series_media_id = dp.media_id "
                + "    LEFT JOIN user_rev urev_inner ON urev_inner.media_id = dp.media_id "
                + "    WHERE COALESCE(dp.moderation_status, 'CLEAN') <> 'MOD_HIDDEN' "
                + "    GROUP BY dp.media_id"
                + ") "
                + "SELECT m.id, m.tmdb_id, m.title, m.media_type, m.genre, m.country, "
                + "    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, m.is_family_safe, "
                + "    m.director, m.original_language, m.top_cast, "
                + "    COALESCE(ec.ep_count, 0) AS cached_ep_count, "
                + "    (uep.series_media_id IS NOT NULL) AS has_progress_row, "
                + "    COALESCE(uep.highest_season, 1) AS highest_season, "
                + "    COALESCE(uep.highest_episode, 0) AS highest_episode, "
                + "    uep.watch_status, "
                + "    COALESCE(uep.ep_row_id, 0) AS progress_row_id, "
                + "    (urev.media_id IS NOT NULL) AS movie_reviewed, "
                + "    urev.overall_score AS user_latest_score, "
                + "    urev.watched_date AS user_watched_date, "
                + "    COALESCE(pr.total_posts, 0) AS total_posts, "
                + "    COALESCE(pr.spoiler_free_posts, 0) AS spoiler_free_posts, "
                + "    COALESCE(pr.unlocked_posts, 0) AS unlocked_posts, "
                + "    GREATEST(0, COALESCE(pr.total_posts, 0) - COALESCE(pr.unlocked_posts, 0)) AS locked_posts, "
                + "    COALESCE(pr.participant_count, 0) AS participant_count, "
                + "    pr.latest_post_at "
                + "FROM media_items m "
                + "LEFT JOIN ep_counts ec ON ec.series_media_id = m.id "
                + "LEFT JOIN user_ep uep ON uep.series_media_id = m.id "
                + "LEFT JOIN user_rev urev ON urev.media_id = m.id "
                + "LEFT JOIN post_rollups pr ON pr.media_id = m.id "
                + "ORDER BY m.title ASC, m.id ASC";

        return jdbcTemplate.query(sql, HUB_ROLLUP_MAPPER, userId, userId, userId);
    }

    /**
     * Fetches the viewer's active watchlist membership, latest review status, and episode tracker
     * progress for a single {@code mediaId} in one query.
     */
    public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
        if (userId == null || mediaId == null) {
            return new UserTitleContext(false, false, null, null, null);
        }
        String sql = "SELECT "
                + "    EXISTS ("
                + "        SELECT 1 FROM watchlist_items w "
                + "        WHERE w.user_id = ? AND w.media_id = ? AND w.is_archived = FALSE"
                + "    ) AS in_active_watchlist, "
                + "    rev.overall_score AS user_latest_score, "
                + "    rev.watched_date AS user_watched_date, "
                + "    ep.id AS ep_id, "
                + "    ep.highest_season, "
                + "    ep.highest_episode, "
                + "    ep.watch_status, "
                + "    ep.target_finish_date, "
                + "    m.backdrop_path, "
                + "    m.director, "
                + "    m.original_language, "
                + "    m.top_cast "
                + "FROM (SELECT 1) AS single_row "
                + "LEFT JOIN LATERAL ("
                + "    SELECT " + WEIGHTED_OVERALL_SQL + " AS overall_score, r.watched_date "
                + "    FROM reviews r "
                + "    WHERE r.user_id = ? AND r.media_id = ? "
                + "    ORDER BY r.watched_date DESC, r.created_at DESC, r.id DESC "
                + "    LIMIT 1"
                + ") rev ON TRUE "
                + "LEFT JOIN episode_progress ep "
                + "    ON ep.user_id = ? AND ep.series_media_id = ? "
                + "LEFT JOIN media_items m "
                + "    ON m.id = ?";

        List<UserTitleContext> rows = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> {
                    boolean inWatchlist = rs.getBoolean("in_active_watchlist");
                    Double score = getNullableDouble(rs, "user_latest_score");
                    Date watchedSql = rs.getDate("user_watched_date");
                    LocalDate watchedDate = watchedSql != null ? watchedSql.toLocalDate() : null;
                    boolean reviewed = score != null;

                    EpisodeProgress progress = null;
                    long epId = rs.getLong("ep_id");
                    if (!rs.wasNull()) {
                        progress = new EpisodeProgress();
                        progress.setId(epId);
                        progress.setUserId(userId);
                        progress.setSeriesMediaId(mediaId);
                        progress.setHighestSeason(rs.getInt("highest_season"));
                        progress.setHighestEpisode(rs.getInt("highest_episode"));
                        progress.setWatchStatus(rs.getString("watch_status"));
                        Date targetDate = rs.getDate("target_finish_date");
                        if (targetDate != null) {
                            progress.setTargetFinishDate(targetDate.toLocalDate());
                        }
                    }
                    return new UserTitleContext(
                            inWatchlist,
                            reviewed,
                            score,
                            watchedDate,
                            progress,
                            rs.getString("backdrop_path"),
                            rs.getString("director"),
                            rs.getString("original_language"),
                            rs.getString("top_cast")
                    );
                },
                userId, mediaId, userId, mediaId, userId, mediaId, mediaId
        );
        return rows.isEmpty()
                ? new UserTitleContext(false, false, null, null, null)
                : rows.get(0);
    }

    /**
     * Fetches all discussion posts for {@code mediaId} joined with author display name and role,
     * ordered chronologically within each checkpoint.
     */
    public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId) {
        return findPostsWithAuthorsByMediaId(mediaId, null);
    }

    public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId, Long viewerUserId) {
        if (mediaId == null) {
            return List.of();
        }
        if (jdbcTemplate == null) {
            return findPostsWithAuthorsByMediaId(mediaId);
        }
        String sql = "SELECT dp.id, dp.author_id, u.name AS author_name, u.role AS author_role, "
                + "    dp.media_id, dp.checkpoint_season, dp.checkpoint_episode, "
                + "    dp.content, dp.report_count, dp.is_quarantined, dp.created_at, "
                + "    CASE WHEN ? IS NULL THEN FALSE ELSE EXISTS ("
                + "        SELECT 1 FROM spoiler_reports sr "
                + "        WHERE sr.post_id = dp.id AND sr.reporter_id = ? AND sr.resolution_status = 'PENDING'"
                + "    ) END AS reported_by_viewer "
                + "FROM discussion_posts dp "
                + "JOIN users u ON u.id = dp.author_id "
                + "WHERE dp.media_id = ? AND COALESCE(dp.moderation_status, 'CLEAN') <> 'MOD_HIDDEN' "
                + "ORDER BY dp.checkpoint_season ASC, dp.checkpoint_episode ASC, dp.created_at ASC, dp.id ASC";
        return jdbcTemplate.query(sql, AUTHOR_POST_MAPPER, viewerUserId, viewerUserId, mediaId);
    }

    public Optional<DiscussionAuthorPost> findPostByIdAndMediaId(Long postId, Long mediaId) {
        if (postId == null || mediaId == null) {
            return Optional.empty();
        }
        String sql = "SELECT dp.id, dp.author_id, u.name AS author_name, u.role AS author_role, "
                + "    dp.media_id, dp.checkpoint_season, dp.checkpoint_episode, "
                + "    dp.content, dp.report_count, dp.is_quarantined, dp.created_at, "
                + "    FALSE AS reported_by_viewer "
                + "FROM discussion_posts dp "
                + "JOIN users u ON u.id = dp.author_id "
                + "WHERE dp.id = ? AND dp.media_id = ? AND COALESCE(dp.moderation_status, 'CLEAN') <> 'MOD_HIDDEN'";
        List<DiscussionAuthorPost> list = jdbcTemplate.query(sql, AUTHOR_POST_MAPPER, postId, mediaId);
        return list.stream().findFirst();
    }

    public Long insertPost(Long authorId,
                           Long mediaId,
                           int checkpointSeason,
                           int checkpointEpisode,
                           String content) {
        return insertPostWithShield(authorId, mediaId, checkpointSeason, checkpointEpisode, content, false, "CLEAN", 0, null);
    }

    public Long insertPostWithShield(Long authorId,
                                     Long mediaId,
                                     int checkpointSeason,
                                     int checkpointEpisode,
                                     String content,
                                     boolean preShielded,
                                     String moderationStatus,
                                     int riskScore,
                                     String riskClues) {
        if (jdbcTemplate == null) {
            return insertPost(authorId, mediaId, checkpointSeason, checkpointEpisode, content);
        }
        String safeStatus = (moderationStatus == null || moderationStatus.isBlank()) ? "CLEAN" : moderationStatus;
        String sql = "INSERT INTO discussion_posts "
                + "(author_id, media_id, checkpoint_season, checkpoint_episode, content, "
                + "is_quarantined, moderation_status, risk_score, risk_clues) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
        return jdbcTemplate.queryForObject(
                sql,
                Long.class,
                authorId,
                mediaId,
                checkpointSeason,
                checkpointEpisode,
                content,
                preShielded,
                safeStatus,
                riskScore,
                riskClues
        );
    }

    public int updateOwnPost(Long postId,
                             Long authorId,
                             Long mediaId,
                             int checkpointSeason,
                             int checkpointEpisode,
                             String content) {
        if (postId == null || authorId == null || mediaId == null) {
            return 0;
        }
        // Preserve is_quarantined on plain edits; authors clear flags via Quick-Fix forward tag move.
        String sql = "UPDATE discussion_posts "
                + "SET checkpoint_season = ?, checkpoint_episode = ?, content = ?, "
                + "    content_updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ? AND author_id = ? AND media_id = ?";
        return jdbcTemplate.update(sql, checkpointSeason, checkpointEpisode, content, postId, authorId, mediaId);
    }

    public int deleteOwnPost(Long postId, Long authorId, Long mediaId) {
        if (postId == null || authorId == null || mediaId == null) {
            return 0;
        }
        String sql = "DELETE FROM discussion_posts WHERE id = ? AND author_id = ? AND media_id = ?";
        return jdbcTemplate.update(sql, postId, authorId, mediaId);
    }

    private static HubMediaRollup mapHubRollup(ResultSet rs) throws SQLException {
        MediaItem m = new MediaItem();
        m.setId(rs.getLong("id"));
        m.setTmdbId(rs.getString("tmdb_id"));
        m.setTitle(rs.getString("title"));
        m.setMediaType(rs.getString("media_type"));
        m.setGenre(rs.getString("genre"));
        m.setCountry(rs.getString("country"));
        m.setReleaseYear((Integer) rs.getObject("release_year"));
        m.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        m.setVibeTags(rs.getString("vibe_tags"));
        m.setPosterPath(rs.getString("poster_path"));
        m.setOverview(rs.getString("overview"));
        m.setFamilySafe(rs.getBoolean("is_family_safe"));
        m.setDirector(rs.getString("director"));
        m.setOriginalLanguage(rs.getString("original_language"));
        m.setTopCast(rs.getString("top_cast"));

        Double userLatestScore = getNullableDouble(rs, "user_latest_score");
        Date watchedSql = rs.getDate("user_watched_date");
        LocalDate userWatchedDate = watchedSql != null ? watchedSql.toLocalDate() : null;
        Timestamp latestTs = rs.getTimestamp("latest_post_at");
        LocalDateTime latestPostAt = latestTs != null ? latestTs.toLocalDateTime() : null;

        return new HubMediaRollup(
                m,
                rs.getInt("cached_ep_count"),
                rs.getBoolean("has_progress_row"),
                rs.getInt("highest_season"),
                rs.getInt("highest_episode"),
                rs.getString("watch_status"),
                rs.getLong("progress_row_id"),
                rs.getBoolean("movie_reviewed"),
                userLatestScore,
                userWatchedDate,
                rs.getInt("total_posts"),
                rs.getInt("spoiler_free_posts"),
                rs.getInt("unlocked_posts"),
                rs.getInt("locked_posts"),
                rs.getInt("participant_count"),
                latestPostAt
        );
    }

    private static DiscussionAuthorPost mapAuthorPost(ResultSet rs) throws SQLException {
        Timestamp createdTs = rs.getTimestamp("created_at");
        LocalDateTime createdAt = createdTs != null ? createdTs.toLocalDateTime() : null;
        return new DiscussionAuthorPost(
                rs.getLong("id"),
                rs.getLong("author_id"),
                rs.getString("author_name"),
                rs.getString("author_role"),
                rs.getLong("media_id"),
                rs.getInt("checkpoint_season"),
                rs.getInt("checkpoint_episode"),
                rs.getString("content"),
                rs.getInt("report_count"),
                rs.getBoolean("is_quarantined"),
                createdAt,
                rs.getBoolean("reported_by_viewer")
        );
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double val = rs.getDouble(column);
        return rs.wasNull() ? null : val;
    }
}
